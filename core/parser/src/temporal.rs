//! Civil dates are resolved against the supplied instant and zone.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;
use jiff::{ZonedDateTime, tz::AmbiguousOffset};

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
    /// A date has no time of day. A question about an instant assumes midnight,
    /// and the parsed line has to say so.
    pub fn start_of_day(&self, node: &mut Node) {
        if let Expr::Binary(_, point, _) = &mut node.kind {
            return self.start_of_day(point);
        }
        let mut zone = None;
        let mut day = &*node;
        while let Expr::Convert(inner, crate::Target::Zone(place), _) = &day.kind {
            zone.get_or_insert(place);
            day = inner;
        }
        if let Expr::Date(date) = day.kind {
            let zone = zone.cloned().unwrap_or_else(|| self.home());
            node.kind = Expr::Moment(date.at(0, 0, 0, 0), zone);
        }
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
        let home = self.home();
        let now = self.now_at(&home)?;
        if day {
            return Ok(Value::new(
                Expr::Date(now.date()),
                span,
                Shape::of(Kind::Date),
            ));
        }
        let local = now.date().at(now.hour(), now.minute(), now.second(), 0);
        // A written local time resolves to the first occurrence of a
        // repeated hour. Only a timestamp can reprint the second one.
        if let AmbiguousOffset::Fold { after, .. } =
            now.time_zone().to_ambiguous_timestamp(local).offset()
            && now.offset() == after
        {
            let mut value =
                Value::number(unitcast_number::integer(self.query.now.as_second()), span);
            value.shape.kind = Kind::Moment;
            return value.wrap(Expr::Timestamp, span);
        }
        Ok(Value::new(
            Expr::Moment(local, home),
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
            let value = self.endpoint(SUM)?;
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
            if !self.has(|p| matches!(p, RangeMiddle)) {
                return Err(self.failure(Reason::Syntax));
            }
            self.step();
            let right = self.endpoint(SUM)?;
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
                    self.endpoint(SUM)?
                };
                return self.relative(value, start, after).map(Some);
            }
            // Prefer a day followed by a clock prefix over a city whose
            // name has the same spelling after accent folding.
            if self.has(|r| matches!(r, ClockPrefix)) {
                self.penalty = self.penalty.saturating_sub(crate::weights::CLOCK_TIE);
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
            return Err(error(Reason::UnknownWord, start));
        }
        if self
            .words
            .get(..self.at)
            .and_then(|s| s.last())
            .is_none_or(|w| w.token.text == "(")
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
    pub fn resolve_time(&self, mut value: Value) -> Result<Value> {
        if let Expr::Time(time, zone) = &value.node.kind {
            let zone = zone.clone().unwrap_or_else(|| self.home());
            let date = self.now_at(&zone)?.date();
            value.node.kind = Expr::Moment(date.to_datetime(*time), zone);
            value.shape.kind = Kind::Moment;
        }
        Ok(value)
    }
    pub fn combine_moment(&mut self, mut left: Value, mut right: Value) -> Result<Value> {
        let date_last = right.kind() == Kind::Date;
        if date_last {
            if self.words.first().is_some_and(|w| w.alt.zone.is_some()) {
                // A leading zone introduces only the clock that follows.
                return Err(error(Reason::MissingOperator, right.span()));
            }
            std::mem::swap(&mut left, &mut right)
        }
        let mut span = left.span().union(right.span());
        let (Expr::Date(date), Expr::Time(time, zone)) = (&left.node.kind, &right.node.kind) else {
            return Err(incompatible(span));
        };
        // A clock followed by its date can still have a source zone
        // after the date. Resolve the device default only once both are read.
        let source = if date_last && zone.is_none() {
            let (source, end) = self.clock_zone(false)?;
            if source.is_some() {
                span = span.union(end);
            }
            source
        } else {
            zone.clone()
        };
        let mut result = Value::new(
            Expr::Moment(
                date.to_datetime(*time),
                source.unwrap_or_else(|| self.home()),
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
