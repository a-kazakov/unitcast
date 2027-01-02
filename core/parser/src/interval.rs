//! Completing missing clock fields is limited to ranges.
use crate::{algebra::*, clock::clock, grammar::Reader, search::Result, *};
use Production::*;
use jiff::civil::{Date, Time};
use unitcast_number::{ToPrimitive, integer};
impl Expr {
    pub(super) fn abbreviated(
        &self,
        other: Option<Time>,
        start: bool,
        explicit: bool,
    ) -> Option<Time> {
        let Expr::Number(n, text) = self else {
            return None;
        };
        let mut hour = n.to_integer().to_i32()?;
        let digits = text.as_deref().and_then(|s| s.split_once('.'));
        let minutes = digits.map_or(Some(0), |(_, digits)| digits.parse().ok())?;
        if digits.is_none()
            && let Some(t) = other
        {
            let known = i32::from(t.hour());
            let alternate = hour.rem_euclid(12).saturating_add(12);
            let earlier = (1..=12).contains(&hour) && alternate <= known;
            let later = (1..12).contains(&hour) && hour < known && alternate > known;
            if start && earlier || !start && later && (known < 12 || explicit) {
                hour = alternate
            }
        }
        clock(hour, minutes, 0)
    }
    pub fn calendar_base(&mut self) -> &mut Expr {
        let mut base = self;
        while let Expr::AtZone(n, _) | Expr::Binary(_, n, _) | Expr::Day(n) = base {
            base = &mut n.kind;
        }
        base
    }
}
impl Reader<'_> {
    pub fn remaining(&mut self, value: Value, span: Span, calendar: bool) -> Result<Value> {
        let dates = value.kind() == Kind::Date && calendar;
        let reference = self.reference(span, dates)?;
        self.interval(value, reference, true)
    }
    fn interval(&mut self, mut end: Value, mut start: Value, forward: bool) -> Result<Value> {
        let span = end.span().union(start.span());
        let clock = |v: &Value| v.plain() || v.kind() == Kind::Time;
        let reference = if clock(&start) && clock(&end) {
            if forward {
                IntervalKind::Forward(self.query.now, end.plain() && start.explicit_half)
            } else {
                IntervalKind::Distance
            }
        } else {
            if !start.moment() || !end.moment() {
                return Err(incompatible(span));
            }
            let dates = start.kind() == Kind::Date && end.kind() == Kind::Date;
            if dates || !(end.undated || end.kind() == Kind::Time) {
                return self.moment_operation(Operator::Subtract, end, start);
            }
            start = self.instant(start)?;
            end = self.instant(end)?;
            let mut source = &mut end.node.kind;
            while let Expr::AtZone(n, _) = source {
                source = &mut n.kind;
            }
            if let (Expr::Moment(t, z), Expr::Now(now)) = (source, &start.node.kind) {
                let zone = self.now_at(z)?.time_zone().clone();
                *t = Node::next_clock(t.time(), *now, zone).ok_or_else(|| incompatible(span))?;
                return self.moment_operation(Operator::Subtract, end, start);
            }
            IntervalKind::Next
        };
        let reading = |v: &Value| match v.clock_parts() {
            (Expr::Time(t), z) => Some((Some(*t), z.cloned())),
            (Expr::Number(..), _) => Some((None, None)),
            _ => None,
        };
        let zones = self.query.zones.as_ref();
        let expr = match (reading(&end), reading(&start)) {
            (Some(a), Some(b)) => Node::clock_interval(
                (&end.node, a),
                (&start.node, b),
                reference,
                &self.home(),
                zones,
            )
            .ok_or_else(|| incompatible(span))?,
            // Only a written number can stand for an hour.
            _ if end.plain() || start.plain() => return Err(incompatible(span)),
            _ => Expr::Interval(end.node, start.node, reference),
        };
        Value::new(expr, span, self.duration_shape(span)?).sized(
            end.height.max(start.height),
            end.weight.saturating_add(start.weight),
        )
    }
    pub fn starts_temporal_relation(&self, left: &Value) -> bool {
        if left.kind() == Kind::Date
            && matches!(self.words.get(..self.at), Some([day]) if day.alt.has(|r| matches!(r,RelativeDay)))
            && self.has(|p| matches!(p, RelativePrefix(_)))
            && self.get(1).is_some_and(|w| w.numeric())
            && self.get(2).is_some_and(|w| w.alt.unit.is_some())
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
        let closed = self.has(|p| matches!(p, RangeEndSuffix));
        if closed {
            self.step();
        } else if left.kind() == Kind::Date && amount.kind() == Kind::Time {
            return self.combine_moment(left, amount);
        }
        if closed || amount.moment() || amount.plain() {
            self.penalty = self.penalty.saturating_sub(crate::weights::INTERVAL_END);
            return self.range(left, amount);
        }
        let before = past || self.has(|p| matches!(p, RelativeSuffix(false)));
        self.skip_role(|p| matches!(p, RelativeSuffix(_)));
        use Operator::{Add, Subtract};
        let operator = if before { Subtract } else { Add };
        self.binary(operator, left, amount)
    }
    pub fn range_separator(&mut self, left: &mut Value) -> Result<()> {
        let mut roles = self.word().into_iter().flat_map(|w| w.alt.roles());
        let (_, cycle) = roles
            .find(|(r, _)| matches!(r, RangeMiddle))
            .ok_or_else(|| self.failure(Reason::Syntax))?;
        if let Some(hours) = cycle {
            left.explicit_half = hours == 12;
        }
        self.step();
        Ok(())
    }
    pub fn is_interval(&self, left: &Value) -> bool {
        self.has(|p| matches!(p, RangeMiddle))
            && (left.moment() || left.plain())
            && !self.next_target()
    }
    pub fn range(&mut self, left: Value, right: Value) -> Result<Value> {
        if left.shifted || right.shifted {
            return Err(incompatible(left.span().union(right.span())));
        }
        self.interval(right, left, true)
    }
    fn duration_shape(&self, span: Span) -> Result<Shape> {
        self.duration_dimension()
            .cloned()
            .map(Shape::quantity)
            .ok_or_else(|| incompatible(span))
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
        let duration = self.duration_shape(span)?;
        // Only elapsed time makes sense after a duration and a minus sign.
        // The two quantities need not use the same first unit.
        if operator == Operator::Subtract
            && !left.moment()
            && left.shape.dim == duration.dim
            && let Expr::Time(t) = &right.node.kind
            && !right.explicit_half
            && !right.shifted
            && right
                .span()
                .text(&self.query.text)
                .is_some_and(|text| text.contains(':'))
        {
            let fields = [t.hour(), t.minute(), t.second()].map(|n| integer(i64::from(n)));
            let elapsed = self.duration(right.span(), &fields, false)?;
            return self.binary(operator, left, elapsed);
        }
        if operator == Operator::Add
            && matches!(
                (left.kind(), right.kind()),
                (Kind::Date, Kind::Time) | (Kind::Time, Kind::Date)
            )
        {
            return self.combine_moment(left, right);
        }
        if operator == Operator::Add && right.moment() {
            std::mem::swap(&mut left, &mut right)
        }
        let dates = left.kind() == Kind::Date && right.kind() == Kind::Date;
        let shape = if operator == Operator::Subtract && left.moment() && right.moment() {
            if left.year_inferred && right.year_inferred {
                align_years(&mut right.node.kind, &mut left.node.kind)
                    .ok_or_else(|| incompatible(span))?;
            }
            if left.shifted || right.shifted {
                return Err(incompatible(span));
            }
            if left.bare_clock() && right.bare_clock() {
                return self.interval(left, right, false);
            }
            if !dates {
                left = self.instant(left)?;
                right = self.instant(right)?
            }
            duration
        } else if matches!(operator, Operator::Add | Operator::Subtract)
            && left.moment()
            && right.shape.dim == duration.dim
        {
            if right.shifted {
                return Err(incompatible(span));
            }
            if left.kind() != Kind::Date || !right.whole_day {
                left = self.instant(left)?;
            }
            Shape::of(left.kind())
        } else {
            return Err(incompatible(span));
        };
        let mut result = left.join(operator, right, shape)?;
        result.whole_day = dates;
        Ok(result)
    }
}

/// Resolve a yearless pair as one interval starting at the next occurrence
/// of its first day. The interval crosses New Year only if the month and day
/// require it. At most eight years separate successive leap days.
fn align_years(start: &mut Expr, end: &mut Expr) -> Option<()> {
    let (start, end) = (start.calendar_base(), end.calendar_base());
    let day = |expr: &Expr| match expr {
        Expr::Date(d) => Some(*d),
        Expr::Moment(local_time, _) => Some(local_time.date()),
        _ => None,
    };
    let set = |expr: &mut Expr, date| match expr {
        Expr::Date(d) => *d = date,
        Expr::Moment(local_time, _) => *local_time = date.to_datetime(local_time.time()),
        _ => {}
    };
    let a = day(start)?;
    let b = day(end)?;
    let crosses = (b.month(), b.day()) < (a.month(), a.day());
    for delta in 0..=8 {
        let year = a.year().checked_add(delta)?;
        let other = year.checked_add(i16::from(crosses))?;
        if let (Ok(from), Ok(to)) = (
            Date::new(year, a.month(), a.day()),
            Date::new(other, b.month(), b.day()),
        ) {
            set(start, from);
            set(end, to);
            return Some(());
        }
    }
    None
}
