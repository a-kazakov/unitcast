//! Calendar durations retain whole-month and whole-day components. Hours and
//! fractions of a day move the instant, independently of civil time changes.
use super::*;
use jiff::{
    SignedDuration, Timestamp, ZonedDateTime,
    civil::{Date, DateTime},
};
use std::ops::{Add, Mul, Sub};
use unitcast_number::{BigInt, CheckedDiv, ToPrimitive};

#[derive(Debug, Default, Clone)]
pub(super) struct CalendarSpan {
    pub months: Fraction,
    pub days: Fraction,
    pub seconds: Fraction,
}

impl CalendarSpan {
    pub fn seconds(seconds: Fraction) -> Self {
        Self {
            seconds,
            ..Default::default()
        }
    }
    pub fn scale(&self, n: &Fraction) -> Self {
        Self {
            months: (&self.months).mul(n),
            days: (&self.days).mul(n),
            seconds: (&self.seconds).mul(n),
        }
    }
    pub fn plus(self, other: Self) -> Self {
        Self {
            months: self.months.add(other.months),
            days: self.days.add(other.days),
            seconds: self.seconds.add(other.seconds),
        }
    }
}

const NANOS: i64 = 1_000_000_000;
fn nanos(value: &Fraction) -> Calc<i128> {
    value
        .mul(BigInt::from(NANOS))
        .floor()
        .to_integer()
        .to_i128()
        .ok_or(OutOfDomain)
}
impl PointInTime {
    fn new(at: ZonedDateTime, zone: NamedZone) -> Calc<Self> {
        if !(1..=9999).contains(&at.year()) {
            return Err(OutOfDomain);
        }
        Ok(Self { at, zone })
    }
    pub(super) fn finish(mut self) -> Calc<Self> {
        let whole = self
            .at
            .timestamp()
            .as_nanosecond()
            .div_euclid(i128::from(NANOS));
        self.at = Timestamp::from_second(i64::try_from(whole).map_err(|_| OutOfDomain)?)
            .map_err(|_| OutOfDomain)?
            .to_zoned_datetime(self.at.time_zone().clone());
        Ok(self)
    }
}

impl Evaluator<'_> {
    /// Find the first source date whose adjusted endpoint reaches the reference instant.
    pub(super) fn occurrence(&self, mut end: Node, now: Timestamp) -> Calc<Value> {
        let mut low = Date::constant(1, 1, 1);
        let mut high = Date::MAX;
        loop {
            let half = low.duration_until(high).as_secs().div_euclid(2);
            let mid = low
                .checked_add(SignedDuration::from_secs(half))
                .map_err(|_| OutOfDomain)?;
            match end.kind.calendar_base() {
                Expr::Date(d) => *d = mid,
                Expr::Moment(t, _) => *t = mid.to_datetime(t.time()),
                _ => return Err(OutOfDomain),
            }
            let value = self.value(&end).map_err(|e| e.reason)?;
            let Value::Moment(ref p) = value else {
                return Err(OutOfDomain);
            };
            if p.at.timestamp() < now {
                low = mid.tomorrow().map_err(|_| OutOfDomain)?;
            } else if low == high {
                return Ok(value);
            } else {
                high = mid;
            }
        }
    }
    pub(super) fn calendar(&self, n: &Fraction, units: &[UnitFactor]) -> Option<CalendarSpan> {
        let [u] = units else { return None };
        if u.exponent != 1 || !u.count.is_one() {
            return None;
        }
        let traits = &self.catalog.unit(&u.id)?.traits;
        if let Some(days) = traits.days {
            Some(CalendarSpan {
                days: n.mul(BigInt::from(days)),
                ..Default::default()
            })
        } else {
            Some(CalendarSpan {
                months: n.mul(BigInt::from(traits.months?)),
                ..Default::default()
            })
        }
    }
    pub(super) fn split_months(&self, span: &CalendarSpan) -> Calc<(Fraction, Fraction)> {
        let months = span.months.trunc();
        let length = &self
            .catalog
            .unit(&self.catalog.month)
            .and_then(|u| u.length.as_ref())
            .ok_or(OutOfDomain)?
            .days;
        let days = (&span.months).sub(&months).mul(length).add(&span.days);
        Ok((months, days))
    }
    pub(super) fn moment(&self, local: DateTime, zone: &NamedZone) -> Calc<PointInTime> {
        // Compatible disambiguation selects the earlier repeated time and
        // carries skipped times forward by the size of the gap.
        let tz = self.zones.resolve(&zone.id).ok_or(OutOfDomain)?;
        PointInTime::new(
            local.to_zoned_datetime(tz).map_err(|_| OutOfDomain)?,
            zone.clone(),
        )
    }
    pub(super) fn timestamp(&self, value: &Fraction) -> Calc<PointInTime> {
        let ts = Timestamp::from_nanosecond(nanos(value)?).map_err(|_| OutOfDomain)?;
        self.at_zone(ts, &self.here)
    }
    pub(super) fn at_zone(&self, ts: Timestamp, zone: &NamedZone) -> Calc<PointInTime> {
        let tz = self.zones.resolve(&zone.id).ok_or(OutOfDomain)?;
        PointInTime::new(ts.to_zoned_datetime(tz), zone.clone())
    }

    pub(super) fn shift(&self, value: Value, span: CalendarSpan) -> Calc<Value> {
        let (months, days) = self.split_months(&span)?;
        let seconds = (&days)
            .sub(days.trunc())
            .mul(BigInt::from(86_400))
            .add(span.seconds);
        let months = jiff::Span::new()
            .try_months(months.to_integer().to_i64().ok_or(OutOfDomain)?)
            .map_err(|_| OutOfDomain)?;
        let days = jiff::Span::new()
            .try_days(days.to_integer().to_i64().ok_or(OutOfDomain)?)
            .map_err(|_| OutOfDomain)?;
        if let Value::Date(date) = value {
            if !seconds.is_zero() {
                return Err(OutOfDomain);
            }
            let date = date
                .checked_add(months)
                .and_then(|x| x.checked_add(days))
                .map_err(|_| OutOfDomain)?;
            return Value::date(date);
        }
        let Value::Moment(p) = value else {
            return Err(OutOfDomain);
        };
        let civil =
            p.at.checked_add(months)
                .and_then(|x| x.checked_add(days))
                .map_err(|_| OutOfDomain)?;
        let total = civil
            .timestamp()
            .as_nanosecond()
            .checked_add(nanos(&seconds)?)
            .ok_or(OutOfDomain)?;
        let at = Timestamp::from_nanosecond(total)
            .map_err(|_| OutOfDomain)?
            .to_zoned_datetime(civil.time_zone().clone());
        PointInTime::new(at, p.zone).map(Value::Moment)
    }

    pub(super) fn difference(&self, a: Date, b: Date) -> Calc<Measure> {
        let seconds = integer(a.duration_since(b).as_secs());
        let days = seconds.checked_div(&integer(86_400)).ok_or(OutOfDomain)?;
        self.quantity(
            days.into(),
            &[UnitFactor::new(&self.catalog.day, 1, Span::default())],
        )
    }
    pub(super) fn elapsed(&self, diff: SignedDuration) -> Calc<Measure> {
        let seconds = Fraction::new(diff.as_nanos().into(), NANOS.into());
        let clock = self.catalog.unit(&self.catalog.clock).ok_or(OutOfDomain)?;
        Ok(Measure {
            source: Some(Target::Unit(vec![UnitFactor::new(
                &clock.id,
                1,
                Span::default(),
            )])),
            calendar: Some(CalendarSpan::seconds(seconds.clone())),
            dimension: clock.dimension.clone(),
            ..Measure::plain(seconds.into())
        })
    }
}
