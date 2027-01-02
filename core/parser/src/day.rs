//! A place changes the local representation of an instant. Relative
//! calendar questions take the date after the change of zone.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;
use unitcast_number::{One, integer};

impl Reader<'_> {
    pub fn zone_operation(&self, left: &Value) -> bool {
        self.has(|p| matches!(p, AtZone))
            || (self.is("→") || self.has(|p| matches!(p, Production::Target | ZoneFirst)))
                && self.zone_follows()
            || left.moment() && self.word().is_some_and(|w| w.alt.zone.is_some())
    }

    pub fn at_zone(&mut self, value: Value) -> Result<Value> {
        let start = value.span();
        if self.is("→") || self.has(|p| matches!(p, Production::Target | AtZone)) {
            self.step();
            self.penalty = self.penalty.saturating_sub(crate::weights::EXPLICIT_TARGET);
        }
        let zone = self.required_zone(self.span())?;
        let span = self.from(start);
        if !value.moment() {
            return Err(incompatible(span));
        }
        self.instant(value)?.wrap(|n| Expr::AtZone(n, zone), span)
    }

    /// The date of a moment in its own zone.
    fn day_of(&mut self, value: Value, span: Span) -> Result<Value> {
        if value.kind() != Kind::Moment {
            return Err(incompatible(span));
        }
        let mut day = value.wrap(Expr::Day, span)?;
        day.shape = Shape::of(Kind::Date);
        Ok(day)
    }

    fn required_zone(&mut self, start: Span) -> Result<NamedZone> {
        self.zone(false)?
            .ok_or_else(|| error(Reason::Syntax, start))
    }

    pub fn day_question(&mut self) -> Result<Option<Value>> {
        if self.has(|p| matches!(p, ZoneDifference)) {
            return self.zone_difference().map(Some);
        }
        // The word for the date is also a function of a moment.
        if self
            .word()
            .is_some_and(|w| w.alt.roles().any(|r| matches!(r, (RelativeDay, None))))
            && self.get(1).is_some_and(|w| w.token.text == "(")
        {
            let start = self.span();
            self.step();
            self.step();
            let moment = self.expression(CONVERSION)?;
            if !self.take(")") {
                return Err(self.failure(Reason::Syntax));
            }
            return self.day_of(moment, self.from(start)).map(Some);
        }
        // Modifiers may surround a place. A following clock instead
        // takes the leading place as its source.
        let start = self.span();
        let mut day = None;
        let mut now = None;
        let mut place = None;
        let mut introduced = false;
        let mut count = 0usize;
        while let Some(w) = self.get(count) {
            if let Some((_, n)) = w.alt.roles().find(|(r, _)| matches!(r, RelativeDay))
                && day.is_none()
            {
                day = Some((w.token.span, n));
            } else if w.alt.zone.is_some() && place.is_none() {
                place = Some(count);
            } else if w
                .alt
                .has(|p| matches!(p, CurrentMoment | ZoneFirst | ZoneLast))
            {
                if now.is_none()
                    || now == Some(start)
                        && place.is_some()
                        && (w.skipped_word || !self.has(|p| matches!(p, CurrentMoment)))
                {
                    now = Some(w.token.span);
                }
            } else {
                let connector = w
                    .alt
                    .has(|p| matches!(p, Production::Target | ReverseScale));
                let joined = self
                    .get(count.saturating_add(1))
                    .is_some_and(|next| match place {
                        None => next.alt.zone.is_some(),
                        Some(_) => next.alt.has(|r| matches!(r, RelativeDay)),
                    });
                if count == 0 || !connector || !joined {
                    break;
                }
                introduced = place.is_none();
            }
            count = count.saturating_add(1);
        }
        let Some(asked) = day.map(|(span, _)| span).or(now) else {
            return Ok(None);
        };
        if !introduced
            && (self.clock_at(count).is_some() || place.is_some_and(|i| self.place_before_clock(i)))
        {
            return Ok(None);
        }
        if place == Some(0) && !self.at_start() {
            return Err(self.failure(Reason::UnknownWord));
        }
        let end = self.at.saturating_add(count);
        let mut value = if let Some(index) = place {
            self.at = self.at.saturating_add(index);
            let place = self.span();
            if self.get(1).is_some_and(|w| w.alt.zone.is_some()) {
                return Err(error(Reason::UnknownWord, place));
            }
            let source = if asked.start > place.start {
                place.union(asked)
            } else {
                asked
            };
            self.at_zone(self.reference(source, false)?)?
        } else {
            if day.is_none_or(|(_, n)| now.is_none() && (n.is_some() || self.get(count).is_some()))
            {
                return Ok(None);
            }
            if matches!(day, Some((_, None))) {
                self.at = end;
                return self.reference(self.from(start), true).map(Some);
            }
            self.reference(asked, false)?
        };
        self.at = self.at.max(end);
        value.node.span = self.from(start);
        if let Some((word, offset)) = day {
            while self.zone_operation(&value) {
                value = self.at_zone(value)?;
            }
            if let Some(delta) = offset
                && delta != 0
            {
                let shift = self.attach(
                    Value::number(integer(i64::from(delta)), word),
                    vec![UnitFactor::new(&self.parser.data.day, 1, word)],
                    false,
                    &Fraction::one(),
                )?;
                value = self.moment_operation(Operator::Add, value, shift)?;
            }
            if now.is_none() || offset.is_none() {
                value = self.day_of(value, self.from(start))?;
            }
        }
        Ok(Some(value))
    }

    fn zone_difference(&mut self) -> Result<Value> {
        let start = self.span();
        self.step();
        self.skip_role(|p| matches!(p, ZoneOpening));
        let first = self.required_zone(start)?;
        self.skip_role(|p| matches!(p, ZoneConnector));
        let second = self.required_zone(start)?;
        let span = self.from(start);
        let noon = self.now_at(&self.home())?.date().at(12, 0, 0, 0);
        let timestamp = |zone| -> Result<_> {
            let tz = self.now_at(zone)?.time_zone().clone();
            Ok(noon
                .to_zoned_datetime(tz)
                .map_err(|_| incompatible(span))?
                .timestamp())
        };
        let local = |z| Value::new(Expr::Moment(noon, z), span, Shape::of(Kind::Moment));
        let (first, second) = if timestamp(&first)? < timestamp(&second)? {
            (local(second), local(first))
        } else {
            (local(first), local(second))
        };
        self.moment_operation(Operator::Subtract, first, second)
    }
}
