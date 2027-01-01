//! Completing missing clock fields is limited to ranges.
use crate::{
    algebra::*,
    clock::clock,
    grammar::{ClockReading, Reader},
    search::Result,
    *,
};
use Production::*;
use jiff::civil::{Date, DateTime};
use unitcast_number::{ToPrimitive, integer};
impl Reader<'_> {
    fn as_clock(&self, mut v: Value, other: &Value, start: bool) -> Option<Value> {
        if !v.plain() {
            return Some(v);
        }
        if other.moment() && other.kind() != Kind::Time {
            return None;
        }
        let Expr::Number(n, text) = &v.node.kind else {
            return None;
        };
        let mut hour = n.to_integer().to_i32()?;
        let minutes = text
            .as_deref()
            .and_then(|s| s.split_once('.'))
            .map_or(Some(0), |(_, digits)| digits.parse().ok())?;
        let flexible = minutes == 0 && text.as_ref().is_none_or(|t| !t.contains('.'));
        if flexible && let Expr::Time(t, _) = &other.node.kind {
            let alternate = hour.rem_euclid(12i32).saturating_add(12);
            if start && hour > 0 && hour <= 12 && alternate <= i32::from(t.hour())
                || !start
                    && (t.hour() < 12 || other.explicit_half)
                    && (1..12).contains(&hour)
                    && hour < i32::from(t.hour())
                    && alternate > i32::from(t.hour())
            {
                hour = alternate
            }
        }
        v.node.kind = Expr::Time(clock(hour, minutes, 0)?, None);
        v.shape = Shape::of(Kind::Time);
        Some(v)
    }
    fn tomorrow(&self, v: Value) -> Result<Value> {
        let mut v = self.resolve_time(v)?;
        let span = v.span();
        if let Expr::Moment(moment, _) = &mut v.node.kind {
            *moment = moment
                .date()
                .tomorrow()
                .map_err(|_| incompatible(span))?
                .to_datetime(moment.time());
        }
        Ok(v)
    }
    fn instant(&self, value: &Value) -> Result<jiff::Timestamp> {
        let invalid = || incompatible(value.span());
        let zone = |id: &str| self.query.zones.resolve(id).ok_or_else(invalid);
        let at = match &value.node.kind {
            Expr::Date(d) => d.to_zoned(zone(&self.home().id)?),
            Expr::Moment(t, place) => t.to_zoned(zone(&place.id)?),
            _ => return Err(invalid()),
        };
        Ok(at.map_err(|_| invalid())?.timestamp())
    }
    pub fn remaining(&mut self, value: Value, span: Span) -> Result<Value> {
        let reference = self.reference(span, value.kind() == Kind::Date)?;
        let clock = value.kind() == Kind::Time;
        let mut end = self.resolve_time(value)?;
        // Compare the instants after applying the destination's daylight
        // saving rules. Only an undated clock can move to the next day.
        if clock && self.instant(&end)?.as_second() < self.query.now.as_second() {
            end = self.tomorrow(end)?;
        }
        self.moment_operation(Operator::Subtract, end, reference)
    }
    pub fn starts_temporal_relation(&self, left: &Value) -> bool {
        if left.kind() == Kind::Date
            && self.at == 1
            && let [date, prefix, count, unit, ..] = self.words.as_slice()
            && date.alt.has(|r| matches!(r, RelativeDay))
            && prefix.alt.has(|p| matches!(p, RelativePrefix(_)))
            && (count.token.value().is_some() || count.alt.number_word().is_some())
            && unit.alt.unit.is_some()
        {
            return true;
        }

        self.has(|p| matches!(p, RangeStartSuffix))
            && self.get(1).is_some()
            && (left.moment()
                || left.plain()
                    && self
                        .words
                        .iter()
                        .skip(self.at)
                        .any(|w| w.alt.has(|p| matches!(p, RangeEndSuffix))))
    }
    pub fn temporal_relation(&mut self, left: Value) -> Result<Value> {
        let past = self.has(|p| matches!(p, RelativePrefix(false)));
        self.step();
        let amount = self.expression(JOIN)?;
        if left.kind() == Kind::Date
            && amount.kind() == Kind::Time
            && !self.has(|p| matches!(p, RangeEndSuffix))
        {
            return self.combine_moment(left, amount);
        }
        if amount.moment() || amount.plain() {
            self.skip_role(|p| matches!(p, RangeEndSuffix));
            self.penalty = self.penalty.saturating_sub(crate::weights::INTERVAL_END);
            return self.range(left, amount);
        }
        if self.has(|p| matches!(p, RangeEndSuffix)) {
            self.step();
            return self.range(left, amount);
        }
        let before = past || self.has(|p| matches!(p, RelativeSuffix(false)));
        self.skip_role(|p| matches!(p, RelativeSuffix(_)));
        self.binary(
            if before {
                Operator::Subtract
            } else {
                Operator::Add
            },
            left,
            amount,
        )
    }
    pub fn is_interval(&self, left: &Value) -> bool {
        self.has(|p| matches!(p, RangeMiddle))
            && (left.moment() || left.plain())
            && !self.next_target()
    }
    pub fn range(&mut self, left: Value, right: Value) -> Result<Value> {
        let span = left.span().union(right.span());
        let mut left = self
            .as_clock(left, &right, true)
            .ok_or_else(|| incompatible(span))?;
        let mut right = self
            .as_clock(right, &left, false)
            .ok_or_else(|| incompatible(span))?;
        if !left.moment() || !right.moment() {
            return Err(incompatible(span));
        }
        if let (Expr::Time(a, None), Expr::Time(b, None)) = (&left.node.kind, &right.node.kind)
            && a > b
        {
            left = self.resolve_time(left)?;
            right = self.tomorrow(right)?
        } else if let (Expr::Time(_, from), Expr::Time(time, to)) =
            (&left.node.kind, &right.node.kind)
            && (from.is_some() || to.is_some())
        {
            // At the start of the range the destination may already have
            // changed dates. Keep its local clock through an offset change.
            left = self.resolve_time(left)?;
            let start = self.instant(&left)?;
            let place = to.clone().unwrap_or_else(|| self.home());
            let zone = self
                .query
                .zones
                .resolve(&place.id)
                .ok_or_else(|| incompatible(span))?;
            let local = start.to_zoned(zone.clone()).date().to_datetime(*time);
            let end = local.to_zoned(zone).map_err(|_| incompatible(span))?;
            right.node.kind = Expr::Moment(local, place);
            right.shape.kind = Kind::Moment;
            if end.timestamp() < start {
                right = self.tomorrow(right)?;
            }
        }
        // Compare instants across zones, then advance the local date
        // so a change of offset preserves the written ending time.
        if left.inferred == Some(Inferred::Week)
            && right.inferred == Some(Inferred::Week)
            && self.instant(&right)? < self.instant(&left)?
            && let Some(b) = local(&right.node.kind)
        {
            let next = b
                .date()
                .checked_add(jiff::Span::new().weeks(1))
                .map_err(|_| incompatible(span))?;
            set_date(&mut right.node.kind, next);
        }
        self.moment_operation(Operator::Subtract, right, left)
    }
    pub fn moment_operation(
        &mut self,
        operator: Operator,
        mut left: Value,
        mut right: Value,
    ) -> Result<Value> {
        let span = left.span().union(right.span());
        if operator == Operator::Subtract
            && (left.plain() && right.kind() == Kind::Time
                || left.kind() == Kind::Time && right.plain())
        {
            return self.range(left, right);
        }
        let duration = self
            .parser
            .data
            .units
            .get(&self.parser.data.clock)
            .ok_or_else(|| incompatible(span))?
            .dimension
            .clone();
        // A break is subtracted from a completed duration, regardless
        // of parentheses. A clock with a zone destination can also
        // take a duration as its second operand.
        let elapsed = operator == Operator::Subtract && left.shape.dim == duration
            || matches!(operator, Operator::Add | Operator::Subtract)
                && left.moment()
                && (self.zone_follows()
                    || matches!(self.clocks, ClockReading::ElapsedFrom(first) if first <= right.span().start));
        if elapsed
            && let Expr::Time(time, None) = &right.node.kind
            && let Some(seconds) = right.clock_seconds.take()
        {
            let fields = [
                integer(i64::from(time.hour())),
                integer(i64::from(time.minute())),
                *seconds,
            ];
            let amount = self.duration(right.span(), &fields, false)?;
            return self.binary(operator, left, amount);
        }
        if operator == Operator::Add && right.moment() {
            std::mem::swap(&mut left, &mut right)
        }
        if right.shifted || left.shifted && right.moment() {
            return Err(incompatible(span));
        }
        let shape = if operator == Operator::Subtract && left.moment() && right.moment() {
            // A later break can still contain ambiguous clock fields.
            // Keep this interval intact unless a target requires a moment.
            if let ClockReading::Ambiguous(first) = self.clocks
                && (span.start..span.end).contains(&first)
            {
                self.clocks = ClockReading::Moment;
            }
            if right.span().start > left.span().start {
                self.shift_start.get_or_insert(right.span().start);
            }
            if left.inferred == Some(Inferred::Year) && right.inferred == Some(Inferred::Year) {
                align_years(&mut right.node.kind, &mut left.node.kind)
                    .ok_or_else(|| incompatible(span))?;
            }
            if let (Expr::Time(a, None), Expr::Time(b, None)) = (&left.node.kind, &right.node.kind)
            {
                if a < b {
                    std::mem::swap(&mut left, &mut right)
                }
            } else {
                left = self.resolve_time(left)?;
                right = self.resolve_time(right)?
            }
            Shape::quantity(duration)
        } else if matches!(operator, Operator::Add | Operator::Subtract)
            && left.moment()
            && right.shape.dim == duration
        {
            left = self.resolve_time(left)?;
            Shape::of(Kind::Moment)
        } else {
            return Err(incompatible(span));
        };
        Value::new(Expr::Binary(operator, left.node, right.node), span, shape).sized(
            left.height.max(right.height),
            left.weight.saturating_add(right.weight),
        )
    }
}

fn local(expr: &Expr) -> Option<DateTime> {
    match expr {
        Expr::Date(d) => Some(d.at(0, 0, 0, 0)),
        Expr::Moment(t, _) => Some(*t),
        _ => None,
    }
}

fn set_date(expr: &mut Expr, date: Date) {
    match expr {
        Expr::Date(d) => *d = date,
        Expr::Moment(t, _) => *t = date.to_datetime(t.time()),
        _ => {}
    }
}

/// Resolve a yearless pair as one interval starting at the next occurrence
/// of its first day. The interval crosses New Year only if the month and day
/// require it. At most eight years separate successive leap days.
fn align_years(start: &mut Expr, end: &mut Expr) -> Option<()> {
    let a = local(start)?;
    let b = local(end)?;
    let crosses = (b.month(), b.day()) < (a.month(), a.day());
    for delta in 0..=8 {
        let year = a.year().checked_add(delta)?;
        let other = year.checked_add(i16::from(crosses))?;
        if let (Ok(from), Ok(to)) = (
            Date::new(year, a.month(), a.day()),
            Date::new(other, b.month(), b.day()),
        ) {
            set_date(start, from);
            set_date(end, to);
            return Some(());
        }
    }
    None
}
