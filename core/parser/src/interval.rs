//! Completing missing clock fields is limited to ranges.
use crate::{algebra::*, clock::clock, grammar::Reader, search::Result, *};
use Production::*;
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
    pub fn remaining(&mut self, value: Value, span: Span) -> Result<Value> {
        let reference = self.reference(span, value.kind() == Kind::Date)?;
        let end = if let (Expr::Moment(now, _), Expr::Time(t, None)) =
            (&reference.node.kind, &value.node.kind)
            && now.time() > *t
        {
            self.tomorrow(value)?
        } else {
            self.resolve_time(value)?
        };
        self.moment_operation(Operator::Subtract, end, reference)
    }
    pub fn starts_temporal_relation(&self, left: &Value) -> bool {
        if left.kind() == Kind::Date
            && self.at == 1
            && self
                .words
                .get(self.at.saturating_sub(1))
                .is_some_and(|w| w.alt.has(|r| matches!(r, RelativeDay)))
            && self.has(|p| matches!(p, RelativePrefix(_)))
            && self
                .get(1)
                .is_some_and(|w| w.token.value().is_some() || w.alt.number_word().is_some())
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
        let range = self.has(|p| matches!(p, RangeMiddle));
        self.step();
        let amount = self.expression(JOIN)?;
        if left.kind() == Kind::Date
            && amount.kind() == Kind::Time
            && !self.has(|p| matches!(p, RangeEndSuffix))
        {
            return self.combine_moment(left, amount);
        }
        if amount.moment() || amount.plain() {
            if self.has(|p| matches!(p, RangeEndSuffix)) {
                let open = self.has(|p| matches!(p, RangeMiddle)) && self.get(1).is_none();
                self.step();
                if open {
                    // The same word can introduce another endpoint if
                    // the two quantities do not make a clock range.
                    return self
                        .range(left, amount)
                        .map_err(|_| self.failure(Reason::Incomplete));
                }
            }
            self.penalty = self.penalty.saturating_sub(4500);
            return self.range(left, amount);
        }
        if self.has(|p| matches!(p, RangeEndSuffix)) {
            self.step();
            return self.range(left, amount);
        }
        let before = past || self.has(|p| matches!(p, RelativeSuffix(false)));
        if self.has(|p| matches!(p, RelativeSuffix(_))) {
            let end = self.span();
            self.step();
            // If the result must be a duration, the relation can
            // introduce an endpoint relative to the supplied present.
            if range && self.duration_group() {
                let right = self.relative(amount, end, !before)?;
                return self.range(left, right);
            }
        }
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
    /// A suffix can make an amount into a complete endpoint even
    /// when the range marker can also introduce a rate or a zone.
    pub fn relative_endpoint(&self, offset: usize) -> bool {
        matches!(
            self.words.get(self.at.saturating_add(offset)..),
            Some([relation, count, unit, end, ..])
                if relation.alt.has(|p| matches!(p, RangeMiddle))
                    && (count.token.value().is_some() || count.alt.number_word().is_some())
                    && unit.alt.unit.is_some()
                    && end.alt.has(|p| matches!(p, RelativeSuffix(_)))
        )
    }
    pub fn range(&mut self, left: Value, right: Value) -> Result<Value> {
        let span = left.span().union(right.span());
        let mut left = self
            .as_clock(left, &right, true)
            .ok_or_else(|| incompatible(span))?;
        let mut right = self
            .as_clock(right, &left, false)
            .ok_or_else(|| incompatible(span))?;
        if !left.moment() || !right.moment() || left.shifted || right.shifted {
            return Err(incompatible(span));
        }
        if let (Expr::Time(a, None), Expr::Time(b, None)) = (&left.node.kind, &right.node.kind)
            && a > b
        {
            left = self.resolve_time(left)?;
            right = self.tomorrow(right)?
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
        // Only elapsed time makes sense after a duration and a minus sign.
        // The two quantities need not use the same first unit.
        if operator == Operator::Subtract
            && !left.moment()
            && left.shape.dim == duration
            && let Expr::Time(t, None) = &right.node.kind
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
        if operator == Operator::Add && right.moment() {
            std::mem::swap(&mut left, &mut right)
        }
        let shape = if operator == Operator::Subtract && left.moment() && right.moment() {
            if left.year_inferred && right.year_inferred {
                align_years(&mut right.node.kind, &mut left.node.kind)
                    .ok_or_else(|| incompatible(span))?;
            }
            if left.shifted || right.shifted {
                return Err(incompatible(span));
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
            if right.shifted {
                return Err(incompatible(span));
            }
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

/// Resolve a yearless pair as one interval starting at the next occurrence
/// of its first day. The interval crosses New Year only if the month and day
/// require it. At most eight years separate successive leap days.
fn align_years(start: &mut Expr, end: &mut Expr) -> Option<()> {
    use jiff::civil::Date;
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
