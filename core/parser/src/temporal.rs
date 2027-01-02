//! Civil dates are resolved against the supplied instant and zone.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;
use jiff::ZonedDateTime;

impl Value {
    pub fn bare_clock(&self) -> bool {
        self.kind() == Kind::Time && !matches!(self.node.kind, Expr::SourceZone(..))
    }
    pub fn clock_parts(&self) -> (&Expr, Option<&NamedZone>) {
        match &self.node.kind {
            Expr::SourceZone(t, zone) => (&t.kind, Some(zone)),
            t => (t, None),
        }
    }
    pub fn local(self, zone: Option<NamedZone>, span: Span) -> Result<Self> {
        match zone {
            Some(z) => self.wrap(|n| Expr::SourceZone(n, z), span),
            None => Ok(self),
        }
    }
}

impl Reader<'_> {
    // Reading an endpoint retains the enclosing range or shift on
    // the stack. Charge one extra level until that endpoint returns.
    fn endpoint(&mut self, min: u8) -> Result<Value> {
        self.depth = self.depth.saturating_add(1);
        let result = self.expression(min);
        self.depth = self.depth.saturating_sub(1);
        result
    }

    pub fn home(&self) -> NamedZone {
        self.parser.data.zones.name_of(&self.query.zone)
    }
    pub fn now_at(&self, zone: &NamedZone) -> Result<ZonedDateTime> {
        let tz = self
            .query
            .zones
            .resolve(&zone.id)
            .ok_or_else(|| self.failure(Reason::InvalidNumber))?;
        Ok(self.query.now.to_zoned_datetime(tz))
    }
    pub fn reference(&self, span: Span, day: bool) -> Result<Value> {
        let (expr, kind) = if day {
            (Expr::Date(self.now_at(&self.home())?.date()), Kind::Date)
        } else {
            let now = jiff::Timestamp::from_second(self.query.now.as_second())
                .map_err(|_| incompatible(span))?;
            (Expr::Now(now), Kind::Moment)
        };
        Ok(Value::new(expr, span, Shape::of(kind)))
    }
    // Count questions can precede or follow their endpoint. Only a unit
    // in the question itself determines the kind of subtraction. One
    // word can hold both the question and its unit.
    fn calendar_count(&self) -> bool {
        let asked = |w: &crate::grammar::WordAt<'_>| w.alt.has(|p| matches!(p, UnitQuestion));
        let unit = match self.words.as_slice() {
            [ask, unit, ..] if asked(ask) => Some(*unit),
            [unit, ..] if unit.alt.unit.is_some() => Some(*unit),
            _ if self.has(|p| matches!(p, CountUnit)) => self.word(),
            _ if self.has(|p| matches!(p, UnitQuestion)) => self.get(1),
            _ => None,
        };
        let Some(u) = unit.and_then(|w| self.parser.data.spellings.get(w.alt.unit?)) else {
            return false;
        };
        matches!(u.reading.factors.as_slice(), [(id, 1)] if self.calendar_unit(id))
    }
    pub fn temporal(&mut self) -> Result<Option<Value>> {
        if !self.default(|p| matches!(p, Calendar)) {
            return Ok(None);
        }
        let Some(word) = self.word() else {
            return Ok(None);
        };
        let start = self.span();
        if self.has(|p| matches!(p, WeekOffset(_) | WeekdayShift(_)))
            && let Some(day) = self.calendar()?
        {
            return Ok(Some(day));
        }
        let relative = self.at == 0
            && self.has(|p| matches!(p, RelativePrefix(_)))
            && self
                .get(1)
                .is_some_and(|w| w.numeric() || w.alt.unit.is_some());
        // An opening range end is anchored to now. A leading
        // question may specify which unit should express the wait.
        let before = self.words.get(..self.at).unwrap_or_default();
        let opening = match before {
            [] => true,
            [unit] => unit.alt.unit.is_some(),
            [ask, unit] => ask.alt.has(|p| matches!(p, UnitQuestion)) && unit.alt.unit.is_some(),
            _ => false,
        };
        if opening && !relative && self.has(|p| matches!(p, RangeEnd)) {
            let start = before
                .last()
                .map_or(start, |unit| unit.token.span.union(start));
            self.step();
            let value = self.endpoint(SUM)?;
            return self
                .remaining(value, start, self.calendar_count())
                .map(Some);
        }
        if (!relative
            || self
                .words
                .iter()
                .skip(self.at)
                .any(|w| w.alt.has(|p| matches!(p, RangeMiddle))))
            && self.has(|p| matches!(p, RangeStart))
        {
            self.step();
            self.range_start = true;
            let opening = self.word();
            let endpoint = self.get(1);
            let mut left = self.endpoint(SUM)?;
            self.range_start = false;
            // A two-word opening may share its second word with a
            // clock prefix. Keep both words outside the first hour.
            if left.kind() == Kind::Time
                && let Some(mark) = opening
                && mark.alt.has(|p| matches!(p, ClockPrefix))
                && let Some(hour) = endpoint
                && hour.token.value().is_some()
                && let Some(phrase) = start.union(mark.token.span).text(&self.query.text)
                && self
                    .parser
                    .role_in(&folded_key(phrase), |r| matches!(r, RangeStart))
            {
                left.node.span.start = hour.token.span.start;
            }
            if left.moment() && self.word().is_some_and(|w| w.token.value().is_some()) {
                let mut amount = self.endpoint(SUM)?;
                // A shift from a moment, like a relative phrase, names
                // an amount even if its unit can mark a local clock.
                if amount.kind() == Kind::Quantity {
                    amount.shifted = false;
                }
                return self.binary(Operator::Add, left, amount).map(Some);
            }
            // A single opening may also start an unpaired range.
            let paired = word.alt.has(|r| matches!(r, PairedRange));
            let ordinary = word
                .alt
                .roles()
                .filter(|(r, _)| matches!(r, RangeStart))
                .count()
                > 1;
            if self.word().is_some()
                && self.has(|r| matches!(r, PairedRange)) != paired
                && !ordinary
            {
                return Err(error(Reason::Syntax, start));
            }
            self.range_separator(&mut left)?;
            let right = self.endpoint(if left.moment() { JOIN } else { SUM })?;
            let mut result = self
                .range(left, right)
                .map_err(|_| incompatible(self.from(start)))?;
            // A complete opening and closing pair outranks a place
            // or a leading rate with the same spelling.
            self.penalty = self.penalty.saturating_sub(crate::weights::PAIRED_RANGE);
            result.node.span = self.from(start);
            return Ok(Some(result));
        }
        if !relative && self.has(|p| matches!(p, CurrentMoment)) {
            self.step();
            return self.reference(start, false).map(Some);
        }
        if let Some((role, n)) = word.alt.roles().find(|(r, _)| {
            matches!(r, RelativeDay) || self.at == 0 && matches!(r, RelativePrefix(_))
        }) {
            self.step();
            // A question about the day adds nothing to `in three days`. Among
            // other words a unit is that unit, as in `day until noon`.
            if n.is_none()
                && matches!(role, RelativeDay)
                && (self
                    .parser
                    .entries(&folded_key(&word.token.text))
                    .next()
                    .is_some()
                    || self.has(|r| matches!(r, RelativePrefix(_)))
                        && self.get(1).is_some_and(|w| {
                            w.alt.zone.is_none() && !w.alt.has(|r| matches!(r, Epoch))
                        }))
            {
                return Err(error(Reason::Syntax, start));
            }
            if let RelativePrefix(after) = role {
                if self.has(|r| matches!(r, ImpliedOne)) {
                    // A relative phrase with an article can also look
                    // like a bare unit followed by a denominator.
                    self.penalty = self.penalty.saturating_sub(500);
                }
                let value = if self.unit().is_some()
                    && self.get(1).is_none_or(|w| {
                        w.alt.has(|p| matches!(p, CurrentMoment))
                            && w.alt.has(|p| matches!(p, ClockPrefix | ZoneLast))
                    }) {
                    if self.converts(word.token) {
                        return Err(self.failure(Reason::Syntax));
                    }
                    self.implied_one()?
                } else {
                    self.relative_amount = true;
                    let amount = self.endpoint(SUM);
                    self.relative_amount = false;
                    amount?
                };
                return self.relative(value, start, after).map(Some);
            }
            // Prefer a day followed by a clock prefix over a city whose
            // name has the same spelling after accent folding.
            if self.has(|r| matches!(r, ClockPrefix)) {
                self.penalty = self.penalty.saturating_sub(crate::weights::CLOCK_TIE);
            }
            return self.relative_date(start, n.unwrap_or_default()).map(Some);
        }
        if word.alt.zone.is_some() {
            return self.source_clock().map(Some);
        }
        if self.at_start()
            && let Some(value) = self.inflected_duration()?
        {
            return Ok(Some(value));
        }
        if let Some(day) = self.calendar()? {
            return Ok(Some(day));
        }
        self.clock_value(false)
    }
    // An inflected time unit can serve as a denominator after a quantity,
    // or express an interval from now after a bare number.
    fn inflected_duration(&mut self) -> Result<Option<Value>> {
        let Some(number) = self.token().and_then(Token::value) else {
            return Ok(None);
        };
        let Some(word) = self.get(1) else {
            return Ok(None);
        };
        let spellings = &self.parser.data.spellings;
        let Some(entry) = word.alt.unit.and_then(|i| spellings.get(i)) else {
            return Ok(None);
        };
        let [(id, -1)] = entry.reading.factors.as_slice() else {
            return Ok(None);
        };
        if !self.duration_unit(id) {
            return Ok(None);
        }
        let suffix = self.get(2).and_then(|w| {
            w.alt.roles().find_map(|(p, _)| {
                if let RelativeSuffix(after) = p {
                    Some(after)
                } else {
                    None
                }
            })
        });
        // The relative marker may be joined to the unit, or begin
        // inside it and continue in the next word. The catalog also
        // recognizes this inflection as a denominator.
        let ending = word
            .token
            .text
            .char_indices()
            .rev()
            .take(16)
            .filter(|(i, _)| *i > 0)
            .find_map(|(idx, _)| {
                let end = word.token.text.get(idx..)?;
                let phrase = if suffix.is_some() {
                    format!("_{end} {}", self.get(2)?.token.text)
                } else {
                    format!("_{end}")
                };
                self.parser
                    .words
                    .get(&folded_key(&phrase))?
                    .iter()
                    .find_map(|w| match w.sense {
                        crate::lexicon::Sense::Role(RelativeSuffix(after), _) => Some((
                            after,
                            word.token
                                .span
                                .end
                                .saturating_sub(end.encode_utf16().count()),
                        )),
                        _ => None,
                    })
            });
        let Some(after) = suffix.or_else(|| ending.map(|(after, _)| after)) else {
            return Ok(None);
        };
        // A standalone relative marker after a plain duration needs
        // no inferred inflection. The denominator would only recreate
        // the same quantity with a misleading reciprocal label.
        if ending.is_none() && self.has_plain_spelling(&word.token.text, id) {
            return Ok(None);
        }
        let mut unit = word.token.span;
        if let Some((_, end)) = ending {
            unit.end = end;
        }
        let amount = self.attach(
            Value::number(number.clone(), self.span()),
            self.spelled(entry, unit, -1),
            entry.part,
            &entry.reading.count,
        )?;
        self.step();
        self.step();
        if suffix.is_some() {
            self.step();
        }
        let mut relation = self.previous();
        if let Some((_, start)) = ending {
            relation.start = start;
        }
        self.relative(amount, relation, after).map(Some)
    }
    /// Supply missing fields only where an instant is required.
    pub fn instant(&mut self, value: Value) -> Result<Value> {
        let span = value.span();
        match value.kind() {
            Kind::Moment => Ok(value),
            Kind::Date => {
                let zone = value.node.date_zone().is_none().then(|| self.home());
                let clock = Value::new(
                    Expr::Time(jiff::civil::Time::MIN),
                    span,
                    Shape::of(Kind::Time),
                );
                self.combine_moment(value, clock.local(zone, span)?)
            }
            Kind::Time => {
                let home = self.home();
                let zone = value.clock_parts().1.unwrap_or(&home);
                let day = Value::new(
                    Expr::Date(self.now_at(zone)?.date()),
                    span,
                    Shape::of(Kind::Date),
                );
                let mut moment = self.combine_moment(day, value)?;
                moment.undated = true;
                Ok(moment)
            }
            _ => Err(incompatible(span)),
        }
    }
    pub fn combine_moment(&mut self, mut left: Value, mut right: Value) -> Result<Value> {
        if right.kind() == Kind::Date {
            std::mem::swap(&mut left, &mut right);
            if right.bare_clock() {
                let (source, end) = self.clock_zone(false)?;
                let span = right.span().union(end);
                right = right.local(source, span)?;
            }
        }
        let span = left.span().union(right.span());
        if left.kind() != Kind::Date || right.kind() != Kind::Time {
            return Err(incompatible(span));
        }
        let (clock, zone) = right.clock_parts();
        let literal = match (&left.node.kind, clock) {
            (Expr::Date(d), Expr::Time(t)) => Some(Expr::Moment(
                d.to_datetime(*t),
                zone.cloned().unwrap_or_else(|| self.home()),
            )),
            _ => None,
        };
        let (shifted, half) = (right.shifted, right.explicit_half);
        let mut result = left.join(Operator::Add, right, Shape::of(Kind::Moment))?;
        if let Some(kind) = literal {
            result.node.kind = kind;
        }
        result.shifted = shifted;
        result.explicit_half = half;
        Ok(result)
    }
    pub fn relative(&mut self, mut value: Value, span: Span, after: bool) -> Result<Value> {
        if value.moment() {
            return Err(incompatible(value.span().union(span)));
        }
        // The relation calls for an amount, even if the name of its unit
        // can also introduce an hour on a shifted clock.
        value.shifted = false;
        if let Expr::Quantity(number, units) = &mut value.node.kind
            && let Expr::Number(count, None) = &number.kind
            && let Some(unit) = units.first()
            && unit.span.start == number.span.start
            && unit.span.end >= number.span.end
        {
            // With no amount before the unit, a trailing relative
            // word completes a calendar expression. It does not
            // invite a choice between fixed lengths of that unit.
            if span.start >= unit.span.end {
                self.literal_units.insert(unit.span);
            }
            // An implied amount comes from the relation. A counted
            // spelling, or a quantity after a duration marker, names
            // its own amount in the first word of the unit.
            number.span = if span.end <= number.span.start
                && (count != &unitcast_number::integer(1)
                    || span.text(&self.query.text).is_some_and(|name| {
                        self.parser
                            .role_in(&folded_key(name), |r| matches!(r, Lasting))
                    }))
                && let Some(first) = unit
                    .span
                    .text(&self.query.text)
                    .and_then(|text| text.split_whitespace().next())
            {
                Span {
                    start: number.span.start,
                    end: number
                        .span
                        .start
                        .saturating_add(first.encode_utf16().count()),
                }
            } else {
                span
            };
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
            if self.word().is_some()
                && word.alt.has(|r| matches!(r, Infix(..)))
                && let Some(day) = if self.has(|r| matches!(r, RelativeDay)) {
                    Some(self.endpoint(JOIN)?)
                } else if self.get(1).is_some_and(|w| {
                    w.token.text == ":" || w.alt.has(|p| matches!(p, ClockSuffix | Meridiem(_)))
                }) {
                    self.clock_value(false)?
                } else {
                    self.calendar()?
                }
            {
                return self.moment_operation(
                    if after || word.alt.has(|r| matches!(r, RangeStart)) {
                        Operator::Add
                    } else {
                        Operator::Subtract
                    },
                    day,
                    value,
                );
            }
            return self.relative(value, span, after);
        }
        if word.alt.has(|r| matches!(r, RangeEndSuffix)) && value.moment() {
            return self.remaining(value, span, self.calendar_count());
        }
        if word.alt.has(|r| matches!(r, PartSuffix)) {
            let half = unitcast_number::decimal("0.5").map_err(|_| incompatible(span))?;
            return self.apply(Action::FractionalPart, value, Value::number(half, span));
        }
        // An elapsed duration cannot end a countdown. If the suffix
        // can also be ignored, let that reading supply the evidence.
        if word.alt.has(|r| matches!(r, RangeEndSuffix))
            && self
                .words
                .get(self.at.saturating_sub(3))
                .is_some_and(|w| w.token.text == ":")
            && self
                .parser
                .role_in(&folded_key(&word.token.text), |r| matches!(r, Ignore))
        {
            return Err(error(Reason::Syntax, span));
        }
        Ok(value)
    }
}
