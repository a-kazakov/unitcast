//! Civil dates are resolved against the supplied instant and zone.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;
use jiff::civil::DateTime;

impl Reader<'_> {
    pub fn home(&self) -> NamedZone {
        self.parser.data.zones.name_of(&self.query.zone)
    }
    pub fn now_at(&self, zone: &NamedZone) -> Result<DateTime> {
        let tz = self
            .query
            .zones
            .resolve(&zone.id)
            .ok_or_else(|| self.failure(Reason::InvalidNumber))?;
        let now = self.query.now.to_zoned(tz).datetime();
        Ok(now.date().at(now.hour(), now.minute(), 0, 0))
    }
    pub fn reference(&self, span: Span, day: bool) -> Result<Value> {
        let home = self.home();
        let now = self.now_at(&home)?;
        if day {
            return Ok(Value::new(
                Expr::Date(now.date()),
                span,
                Shape::of(Kind::Date),
            ));
        }
        Ok(Value::new(
            Expr::Moment(now, home),
            span,
            Shape::of(Kind::Moment),
        ))
    }
    pub fn temporal(&mut self) -> Result<Option<Value>> {
        if !self.default(|p| matches!(p, Calendar)) {
            return Ok(None);
        }
        let Some(word) = self.word() else {
            return Ok(None);
        };
        let start = self.span();
        if self.has(|p| matches!(p, RangeEnd)) {
            self.step();
            let value = self.expression(SUM)?;
            return self.remaining(value, start).map(Some);
        }
        if self.has(|p| matches!(p, RangeStart)) {
            self.step();
            self.range_start = true;
            let left = self.expression(SUM)?;
            self.range_start = false;
            if left.moment() && self.word().is_some_and(|w| w.token.value().is_some()) {
                let amount = self.expression(SUM)?;
                return self.binary(Operator::Add, left, amount).map(Some);
            }
            if self.word().is_some()
                && word.alt.has(|r| matches!(r, PairedRange))
                    != self.has(|r| matches!(r, PairedRange))
            {
                return Err(error(Reason::Syntax, start));
            }
            if !self.has(|p| matches!(p, RangeMiddle)) {
                return Err(self.failure(Reason::Syntax));
            }
            self.step();
            let right = self.expression(SUM)?;
            let mut result = self
                .range(left, right)
                .map_err(|_| incompatible(self.from(start)))?;
            result.node.span = self.from(start);
            return Ok(Some(result));
        }
        if self.has(|p| matches!(p, CurrentMoment)) {
            self.step();
            return self.reference(start, false).map(Some);
        }
        if let Some((role, n)) = word
            .alt
            .roles()
            .find(|(r, _)| matches!(r, RelativeDay | RelativePrefix(_)))
        {
            self.step();
            if let RelativePrefix(after) = role {
                let value = if self.unit().is_some() && self.get(1).is_none() {
                    self.implied_one()?
                } else {
                    self.expression(SUM)?
                };
                return self.relative(value, start, after).map(Some);
            }
            let date = self
                .now_at(&self.home())?
                .date()
                .checked_add(
                    jiff::Span::new()
                        .try_days(n.unwrap_or_default())
                        .map_err(|_| incompatible(start))?,
                )
                .map_err(|_| incompatible(start))?;
            return Ok(Some(Value::new(
                Expr::Date(date),
                start,
                Shape::of(Kind::Date),
            )));
        }
        if let Some(zone) = word.alt.zone.clone() {
            self.step();
            if self.has(|p| matches!(p, CurrentMoment))
                || self.has(|p| matches!(p, ZoneLast)) && self.get(1).is_none()
            {
                self.step();
                let now = self.reference(self.previous(), false)?;
                return self
                    .convert(now, crate::Target::Zone(zone), self.from(start))
                    .map(Some);
            }
            if self.has(|p| matches!(p, ZoneLast | Infix(..))) {
                self.step()
            }
            if let Some(mut v) = self.clock_value(false)?
                && let Expr::Time(_, ref mut place) = v.node.kind
            {
                *place = Some(zone);
                v.node.span = self.from(start);
                return Ok(Some(v));
            }
            return Err(error(Reason::UnknownWord, start));
        }
        if let Some(day) = self.calendar()? {
            return Ok(Some(day));
        }
        self.clock_value(false)
    }
    pub fn resolve_time(&self, mut value: Value) -> Result<Value> {
        if let Expr::Time(time, zone) = &value.node.kind {
            let zone = zone.clone().unwrap_or_else(|| self.home());
            let date = self.now_at(&zone)?.date();
            value.node.kind = Expr::Moment(date.to_datetime(*time), zone);
            value.shape.kind = Kind::Moment;
        }
        Ok(value)
    }
    pub fn combine_moment(&self, mut left: Value, mut right: Value) -> Result<Value> {
        if right.kind() == Kind::Date {
            std::mem::swap(&mut left, &mut right)
        }
        let span = left.span().union(right.span());
        let (Expr::Date(date), Expr::Time(time, zone)) = (&left.node.kind, &right.node.kind) else {
            return Err(incompatible(span));
        };
        let mut result = Value::new(
            Expr::Moment(
                date.to_datetime(*time),
                zone.clone().unwrap_or_else(|| self.home()),
            ),
            span,
            Shape::of(Kind::Moment),
        );
        result.shifted = right.shifted;
        result.year_inferred = left.year_inferred;
        Ok(result)
    }
    pub fn relative(&mut self, value: Value, span: Span, after: bool) -> Result<Value> {
        if value.moment() {
            return Err(incompatible(value.span().union(span)));
        }
        let reference = self.reference(span, value.whole_day)?;
        self.moment_operation(
            if after {
                Operator::Add
            } else {
                Operator::Subtract
            },
            reference,
            value,
        )
    }
    pub fn suffix_time(&mut self, value: Value) -> Result<Value> {
        let word = self.word().ok_or_else(|| self.failure(Reason::Syntax))?;
        let span = self.span();
        self.step();
        if let Some((RelativeSuffix(after), _)) = word
            .alt
            .roles()
            .find(|(r, _)| matches!(r, RelativeSuffix(_)))
        {
            return self.relative(value, span, after);
        }
        if word.alt.has(|r| matches!(r, RangeEndSuffix)) && value.moment() {
            return self.remaining(value, span);
        }
        if word.alt.has(|r| matches!(r, PartSuffix)) {
            let half = unitcast_number::decimal("0.5").map_err(|_| incompatible(span))?;
            return self.apply(Action::FractionalPart, value, Value::number(half, span));
        }
        Ok(value)
    }
}
