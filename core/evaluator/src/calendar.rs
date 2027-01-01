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

pub(super) struct Point {
    at: ZonedDateTime,
    zone: NamedZone,
    is_day: bool,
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
impl Point {
    fn new(at: ZonedDateTime, zone: NamedZone, is_day: bool) -> Calc<Self> {
        if !(1..=9999).contains(&at.year()) {
            return Err(OutOfDomain);
        }
        Ok(Self { at, zone, is_day })
    }
    pub fn finish(self, tree: &Node, target: Option<Target>) -> Calc<PointInTime> {
        let written_as = match &tree.kind {
            Expr::Timestamp(n) if matches!(n.kind, Expr::Number(..)) => Some(Target::Timestamp),
            Expr::Date(_) => Some(Target::Zone(self.zone.clone())),
            Expr::Moment(local, zone) if *local == self.at.datetime() => {
                Some(Target::Zone(zone.clone()))
            }
            _ => None,
        };
        let whole = self
            .at
            .timestamp()
            .as_nanosecond()
            .div_euclid(i128::from(NANOS));
        let ts = Timestamp::from_second(i64::try_from(whole).map_err(|_| OutOfDomain)?)
            .map_err(|_| OutOfDomain)?;
        Ok(PointInTime {
            at: ts.to_zoned_datetime(self.at.time_zone().clone()),
            zone: self.zone,
            is_day: self.is_day,
            target,
            written_as,
        })
    }
}

impl Evaluator<'_> {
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
    pub(super) fn date(&self, date: Date) -> Calc<Point> {
        let zone = self.zones.resolve(&self.here.id).ok_or(OutOfDomain)?;
        let at = date.to_zoned_datetime(zone).map_err(|_| OutOfDomain)?;
        Point::new(at, self.here.clone(), true)
    }
    pub(super) fn moment(&self, local: DateTime, zone: &NamedZone) -> Calc<Point> {
        // Compatible disambiguation selects the earlier repeated time and
        // carries skipped times forward by the size of the gap.
        let tz = self.zones.resolve(&zone.id).ok_or(OutOfDomain)?;
        Point::new(
            local.to_zoned_datetime(tz).map_err(|_| OutOfDomain)?,
            zone.clone(),
            false,
        )
    }
    pub(super) fn timestamp(&self, value: &Fraction) -> Calc<Point> {
        let ts = Timestamp::from_nanosecond(nanos(value)?).map_err(|_| OutOfDomain)?;
        Point::new(
            ts.to_zoned_datetime(self.zones.resolve(&self.here.id).ok_or(OutOfDomain)?),
            self.here.clone(),
            false,
        )
    }
    pub(super) fn convert_time(&self, point: Point, target: &Target) -> Calc<Point> {
        if let Target::Day(zone) = target {
            let place = zone.as_ref().unwrap_or(&point.zone);
            let tz = self.zones.resolve(&place.id).ok_or(OutOfDomain)?;
            let date = if point.is_day {
                point.at.date()
            } else {
                point.at.timestamp().to_zoned_datetime(tz.clone()).date()
            };
            let start = date.to_zoned_datetime(tz).map_err(|_| OutOfDomain)?;
            Point::new(start, place.clone(), true)
        } else if let Target::Zone(zone) = target {
            let tz = self.zones.resolve(&zone.id).ok_or(OutOfDomain)?;
            Point::new(
                point.at.timestamp().to_zoned_datetime(tz),
                zone.clone(),
                false,
            )
        } else {
            Ok(point)
        }
    }

    pub(super) fn shift(&self, p: Point, span: CalendarSpan) -> Calc<Point> {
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
        Point::new(at, p.zone, p.is_day && seconds.is_zero())
    }

    pub(super) fn difference(&self, a: Point, b: Point) -> Calc<Measure> {
        if a.is_day && b.is_day {
            let seconds = integer(a.at.date().duration_since(b.at.date()).as_secs());
            let days = seconds.checked_div(&integer(86_400)).ok_or(OutOfDomain)?;
            self.quantity(
                days.into(),
                &[UnitFactor::new(&self.catalog.day, 1, Span::default())],
            )
        } else {
            self.elapsed(a.at.duration_since(&b.at))
        }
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
