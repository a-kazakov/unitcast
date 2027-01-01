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
        Ok(now.date().at(now.hour(), now.minute(), now.second(), 0))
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
        if self.has(|p| matches!(p, WeekOffset(_) | WeekdayShift(_)))
            && let Some(day) = self.calendar()?
        {
            return Ok(Some(day));
        }
        let relative = self.at == 0
            && self.has(|p| matches!(p, RelativePrefix(_)))
            && self.get(1).is_some_and(|w| {
                w.token.value().is_some() || w.alt.number_word().is_some() || w.alt.unit.is_some()
            });
        // An opening range end is anchored to now. A leading
        // question may specify which unit should express the wait.
        let opening = match self.words.get(..self.at) {
            Some([]) => true,
            Some([unit]) => unit.alt.unit.is_some(),
            Some([ask, unit]) => {
                ask.alt.has(|p| matches!(p, UnitQuestion)) && unit.alt.unit.is_some()
            }
            _ => false,
        };
        if opening && !relative && self.has(|p| matches!(p, RangeEnd)) {
            let start = self
                .at
                .checked_sub(1)
                .and_then(|i| self.words.get(i))
                .map_or(start, |unit| unit.token.span.union(start));
            self.step();
            let value = self.expression(SUM)?;
            return self.remaining(value, start).map(Some);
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
            let mut left = self.expression(SUM)?;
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
                    .words
                    .get(&folded_key(phrase))
                    .is_some_and(|ws| {
                        ws.iter()
                            .any(|w| matches!(w.sense, crate::lexicon::Sense::Role(RangeStart, _)))
                    })
            {
                left.node.span.start = hour.token.span.start;
            }
            if left.moment() && self.word().is_some_and(|w| w.token.value().is_some()) {
                let mut amount = self.expression(SUM)?;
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
            if !self.has(|p| matches!(p, RangeMiddle)) {
                return Err(self.failure(Reason::Syntax));
            }
            // A rate or relative connector can absorb the rest of a
            // failed range as its first operand. Another endpoint is
            // still needed in that reading.
            let relation = self
                .word()
                .is_some_and(|w| self.clock_role(w, |p| matches!(p, Infix(..))));
            self.step();
            let right = self.expression(SUM)?;
            let mut result = self.range(left, right).map_err(|_| {
                if relation && self.word().is_none() && !paired {
                    self.failure(Reason::Incomplete)
                } else {
                    incompatible(self.from(start))
                }
            })?;
            // A complete opening and closing pair outranks a place
            // or a leading rate with the same spelling.
            self.penalty = self.penalty.saturating_sub(2);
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
                    self.expression(SUM)?
                };
                return self.relative(value, start, after).map(Some);
            }
            // Prefer a day followed by a clock prefix over a city whose
            // name has the same spelling after accent folding.
            if self.has(|r| matches!(r, ClockPrefix)) {
                self.penalty = self.penalty.saturating_sub(1);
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
            if self.at != 0 {
                return Err(error(Reason::UnknownWord, start));
            }
            self.step();
            if self.has(|p| matches!(p, CurrentMoment)) && self.relative_endpoint(1) {
                self.step();
                let now = self.reference(self.from(start), false)?;
                return self
                    .convert(now, crate::Target::Zone(zone), self.from(start))
                    .map(Some);
            }
            // A second place question asks for the same instant. Keep
            // its destination outside the first question's source.
            if self.has(|p| matches!(p, CurrentMoment | ZoneLast))
                && (self.get(1).is_some_and(|w| w.alt.zone.is_some())
                    && self
                        .get(2)
                        .is_some_and(|w| w.alt.has(|p| matches!(p, CurrentMoment | ZoneLast)))
                    || self
                        .get(1)
                        .is_some_and(|w| w.alt.has(|p| matches!(p, CurrentMoment)))
                        && self.get(2).is_some_and(|w| w.alt.zone.is_some()))
            {
                let question = if self.place_particle(start) {
                    self.span()
                } else {
                    self.shared_zone_suffix().unwrap_or_else(|| self.span())
                };
                let source = start.union(question);
                self.step();
                let now = self.reference(source, false)?;
                return self
                    .convert(now, crate::Target::Zone(zone), self.from(start))
                    .map(Some);
            }
            if self.has(|p| matches!(p, CurrentMoment | ZoneLast))
                && (self.get(1).is_none()
                    || self.get(2).is_none()
                        && self.get(1).is_some_and(|w| {
                            w.alt.roles().any(|r| matches!(r, (RelativeDay, Some(0))))
                        }))
            {
                self.step();
                if self.word().is_some() {
                    self.step();
                }
                let now = self.reference(self.from(start), false)?;
                return self
                    .convert(now, crate::Target::Zone(zone), self.from(start))
                    .map(Some);
            }
            if self.has(|p| matches!(p, ZoneLast | Infix(..))) {
                self.step()
            }
            if let Some(mut v) = self.clock_value(true).map_err(|mut e| {
                if e.reason == Reason::InvalidNumber {
                    e.span = start.union(e.span);
                }
                e
            })? && let Expr::Time(_, ref mut place) = v.node.kind
            {
                if let Some(target) = place.replace(zone) {
                    self.check_bare_place()?;
                    if self.has(|r| matches!(r, CurrentMoment)) {
                        self.step();
                    }
                    v.node.span = start.union(v.node.span);

                    return self
                        .convert(v, crate::Target::Zone(target), self.from(start))
                        .map(Some);
                }

                v.node.span = self.from(start);
                return Ok(Some(v));
            }
            // A place followed by a day-part marker is known. When
            // the numeral cannot start an hour, the marker is the
            // first word that could not attach to the clock.
            if self.has(|p| matches!(p, Meridiem(_) | Night))
                && self.get(1).is_some_and(|w| w.token.value().is_some())
            {
                let mut span = self.span();
                if let Some(text) = span.text(&self.query.text)
                    && let Some(first) = text.split_whitespace().next()
                {
                    span.end = span.start.saturating_add(first.encode_utf16().count());
                }
                return Err(error(Reason::Syntax, span));
            }
            return Err(error(Reason::UnknownWord, start));
        }
        if (self.at == 0 || self.grouped > 0)
            && let Some(value) = self.inflected_duration()?
        {
            return Ok(Some(value));
        }
        if let Some(day) = self.calendar()? {
            return Ok(Some(day));
        }
        self.clock_value(false)
    }
    /// A quotient of a grouped expression cannot have a moment as
    /// numerator. Use this to resolve an otherwise ambiguous suffix.
    pub(super) fn duration_group(&self) -> bool {
        self.grouped > 0 && self.is(")") && self.get(1).is_some_and(|w| w.token.text == "/")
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
        let Some(entry) = word
            .alt
            .unit
            .and_then(|i| self.parser.data.spellings.get(i))
        else {
            return Ok(None);
        };
        let [(id, -1)] = entry.reading.factors.as_slice() else {
            return Ok(None);
        };
        let units = &self.parser.data.units;
        if !units
            .get(id)
            .zip(units.get(&self.parser.data.clock))
            .is_some_and(|(a, b)| a.dimension == b.dimension)
        {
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
        if self.at != 0
            && !(self.get(2).is_some_and(|w| w.token.text == ")")
                && self.get(3).is_some_and(|w| w.token.text == "/"))
        {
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
        if self.duration_group() {
            return Ok(Some(amount));
        }
        let mut relation = self.previous();
        if let Some((_, start)) = ending {
            relation.start = start;
        }
        self.relative(amount, relation, after).map(Some)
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
            if self.words.first().is_some_and(|w| w.alt.zone.is_some()) {
                // A leading zone introduces only the clock that follows.
                return Err(error(Reason::MissingOperator, right.span()));
            }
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
                            .words
                            .get(&folded_key(name))
                            .is_some_and(|words| {
                                words.iter().any(|w| {
                                    matches!(w.sense, crate::lexicon::Sense::Role(Lasting, _))
                                })
                            })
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
                    Some(self.expression(JOIN)?)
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
            return self.remaining(value, span);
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
                .words
                .get(&folded_key(&word.token.text))
                .is_some_and(|entries| {
                    entries
                        .iter()
                        .any(|w| matches!(w.sense, crate::lexicon::Sense::Role(Ignore, _)))
                })
        {
            return Err(error(Reason::Syntax, span));
        }
        Ok(value)
    }
}
