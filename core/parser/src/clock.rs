//! A colon can join fields of a clock reading or of a duration.
use crate::{algebra::*, grammar::Reader, lexicon::Sense, search::Result, *};
use Production::*;
use jiff::civil::Time;
use std::ops::Add;
use unitcast_number::{CheckedDiv, One, Zero, integer};

pub(crate) fn clock(hour: i32, minute: i32, second: i32) -> Option<Time> {
    Time::new(
        hour.try_into().ok()?,
        minute.try_into().ok()?,
        second.try_into().ok()?,
        0,
    )
    .ok()
}
impl Reader<'_> {
    // An ambiguous preposition can be tried as a rate or a target before
    // its clock reading. Diagnose the full clock phrase in either case.
    pub fn clock_role(
        &self,
        word: crate::grammar::WordAt<'_>,
        role: fn(Production) -> bool,
    ) -> bool {
        word.alt.has(role)
            || word.alt.multiple
                && self
                    .parser
                    .words
                    .get(&folded_key(&word.token.text))
                    .is_some_and(|words| {
                        words
                            .iter()
                            .any(|w| matches!(w.sense, Sense::Role(p, _) if role(p)))
                    })
    }

    pub fn zone(&mut self, iso: bool) -> Result<Option<NamedZone>> {
        let start = self.span();
        if self.has(|p| matches!(p, ZoneFirst)) && self.get(1).is_some_and(|w| w.alt.zone.is_some())
        {
            self.step()
        }
        let initial = self.word().and_then(|w| w.alt.zone.clone());
        if initial.is_some() {
            self.step();
            if self.has(|p| matches!(p, ZoneLast)) {
                self.penalty = self.penalty.saturating_sub(1);
                self.step()
            }
        } else if iso && self.has(|p| matches!(p, ZeroOffset)) {
            self.step();
            return Ok(Some(self.parser.data.zones.name_of("+00:00")));
        } else if !iso {
            return Ok(None);
        }
        if self.word().is_some_and(|w| !w.space)
            && (self.is("+") || self.is("-"))
            && self
                .get(1)
                .is_some_and(|w| !w.space && w.token.text.len() <= 2)
            && let Some(hour) = self.whole_at(1)
            && self.get(2).is_none_or(|w| w.alt.unit.is_none())
        {
            // A place on zero offset for part of the year still names a
            // civil zone. Only a fixed zero reference introduces an offset.
            if let Some(name) = &initial {
                let now = self.query.now;
                let universal = self.query.zones.resolve(&name.id).is_some_and(|zone| {
                    zone.to_offset(now).seconds() == 0
                        && zone.preceding(now).next().is_none()
                        && zone.following(now).next().is_none()
                });
                if !universal {
                    return Ok(initial);
                }
            }
            let sign = if self.is("-") { "-" } else { "+" };
            self.step();
            self.step();
            let minute = if self.take(":") {
                let n = self
                    .whole_at(0)
                    .ok_or_else(|| self.failure(Reason::Syntax))?;
                self.step();
                n
            } else {
                0
            };
            if hour > 18 || minute >= 60 || hour == 18 && minute > 0 {
                return Err(error(Reason::InvalidNumber, self.from(start)));
            }
            return Ok(Some(
                self.parser
                    .data
                    .zones
                    .name_of(&format!("{sign}{hour:02}:{minute:02}")),
            ));
        }
        Ok(initial)
    }
    pub(super) fn duration(
        &mut self,
        span: Span,
        digits: &[Fraction],
        short: bool,
    ) -> Result<Value> {
        let mut output = None;
        let zero = digits.iter().all(Zero::is_zero);
        let mut unit = self.parser.data.clock.as_str();
        if short {
            unit = self
                .parser
                .data
                .units
                .get(unit)
                .and_then(|u| u.part.as_deref())
                .ok_or_else(|| incompatible(span))?
        }
        for (index, n) in digits.iter().enumerate() {
            if index != 0 {
                unit = self
                    .parser
                    .data
                    .units
                    .get(unit)
                    .and_then(|u| u.part.as_deref())
                    .ok_or_else(|| incompatible(span))?
            }
            if !n.is_zero() || index == 0 && zero {
                let amount = self.attach(
                    Value::number(n.clone(), span),
                    vec![UnitFactor::new(unit, 1, span)],
                    false,
                    &Fraction::one(),
                )?;
                output = Some(if let Some(sum) = output {
                    self.binary(Operator::Add, sum, amount)?
                } else {
                    amount
                });
            }
        }
        output.ok_or_else(|| incompatible(span))
    }
    pub fn starts_with_duration(&self, unit: &UnitSpelling) -> bool {
        let data = &self.parser.data;
        let Some((id, 1)) = unit.reading.factors.first() else {
            return false;
        };
        data.units
            .get(id)
            .zip(data.units.get(&data.clock))
            .is_some_and(|(first, clock)| first.dimension == clock.dimension)
    }

    fn clock_mark(&self) -> Option<bool> {
        self.word()?.alt.roles().find_map(|(r, _)| {
            if let Meridiem(before) = r {
                Some(before)
            } else {
                None
            }
        })
    }

    pub fn zone_follows(&self) -> bool {
        self.get(1).is_some_and(|next| {
            next.alt.zone.is_some()
                || next
                    .alt
                    .has(|r| matches!(r, Production::Target | ZoneFirst))
                    && self.get(2).is_some_and(|w| w.alt.zone.is_some())
        })
    }

    // Once the source is fixed, a bare place can only be the final
    // destination. Another conversion needs a marker before the first
    // destination too. Point at its first unbound word.
    pub(super) fn check_bare_place(&self) -> Result<()> {
        let mut remaining = self.words.iter().skip(self.at);
        let second = remaining.find(|w| {
            w.alt.zone.is_some()
                || !w
                    .alt
                    .has(|p| matches!(p, CurrentMoment | ZoneFirst | Production::Target))
                    && !self.converts(w.token)
        });
        if second.is_some_and(|w| w.alt.zone.is_some())
            && let Some(first) = self
                .words
                .get(..self.at)
                .and_then(|prior| prior.iter().rev().find(|w| w.alt.zone.is_some()))
        {
            let mut span = first.token.span;
            if !self.word().is_some_and(|w| w.alt.zone.is_some())
                && let Some(word) = span
                    .text(&self.query.text)
                    .and_then(|name| name.split_whitespace().next())
            {
                span.end = span.start.saturating_add(word.encode_utf16().count());
            }
            return Err(error(Reason::UnknownWord, span));
        }
        Ok(())
    }

    // Some phrases for the present also ask for a number of hours.
    // A final word for the present on its own keeps the place reading.
    fn asks_amount(&self) -> bool {
        let Some((first, rest)) = self.token().and_then(|t| t.text.split_once(' ')) else {
            return false;
        };
        self.parser
            .words
            .get(&folded_key(first))
            .is_some_and(|words| {
                words
                    .iter()
                    .any(|w| matches!(w.sense, Sense::Role(UnitQuestion, _)))
            })
            && !rest.split_whitespace().next_back().is_some_and(|last| {
                self.parser
                    .words
                    .get(&folded_key(last))
                    .is_some_and(|words| {
                        words
                            .iter()
                            .any(|w| matches!(w.sense, Sense::Role(CurrentMoment, _)))
                    })
            })
    }

    /// A question about the time may stand between a moment and its
    /// destination or after a named place.
    pub fn time_question(&mut self, left: &Value) -> Result<bool> {
        if !left.moment() || !self.has(|p| matches!(p, CurrentMoment)) {
            return Ok(false);
        }
        let destination = self.zone_follows();
        // A question about the present cannot supply an hour for
        // a preceding calendar day or a relative date.
        if destination
            && !self.has(|p| matches!(p, ClockPrefix | ZoneLast))
            && matches!(left.node.kind, Expr::Date(_) | Expr::Binary(..))
            && self.asks_amount()
        {
            let span = left.span().union(self.span());
            self.step();
            if self.has(|r| matches!(r, Production::Target)) {
                self.step();
            }
            self.zone(false)?;
            return Err(incompatible(span));
        }
        Ok(destination
            || match &left.node.kind {
                Expr::Time(_, Some(_)) | Expr::Convert(..) => true,
                Expr::Moment(_, zone) => zone.source.is_some(),
                _ => false,
            })
    }
    /// A written clock prefix also serves as a relation in many languages.
    /// Try its clock reading before taking an operator or the end of a range.
    pub fn leading_clock(&mut self, following_day: bool) -> Result<Option<Value>> {
        if !self.default(|p| matches!(p, Calendar)) {
            return Ok(None);
        }
        if following_day
            && (self.has(|p| matches!(p, HalfClock))
                || self.token().is_some_and(|t| t.value().is_some())
                    && self.get(1).is_some_and(|w| w.token.text == ":"))
        {
            return self.clock_value(true);
        }
        let standalone = self.at == 0 || following_day;
        if self.has(|p| matches!(p, ClockPrefix) || standalone && matches!(p, LeadingRate))
            && self.get(1).is_some_and(|w| {
                w.alt.has(|p| matches!(p, WeekdayShift(_) | WeekOffset(_)))
                    || w.alt.uses.iter().any(|s| matches!(s, Sense::Weekday(_)))
            })
        {
            let start = self.span();
            let at = self.at;
            self.step();
            if let Some(mut day) = self.calendar()? {
                day.node.span = self.from(start);
                return Ok(Some(day));
            }
            self.at = at;
        }
        if self.at == 0
            && self.has(|r| matches!(r, CurrentMoment | ZoneFirst))
            && self.zone_follows()
        {
            let start = self.span();
            let named_now = self.has(|p| matches!(p, CurrentMoment));
            let mut now = self.reference(start, false)?;
            self.step();
            let implicit = self.word().is_some_and(|w| w.alt.zone.is_some());
            if self.has(|r| matches!(r, Production::Target)) {
                self.step();
            }
            let place = self.span();
            let zone = self
                .zone(false)?
                .ok_or_else(|| self.failure(Reason::Syntax))?;
            if implicit {
                self.check_bare_place()?;
            }
            // With an intervening place particle the complete trailing
            // question supplies the reference instead of a leading word.
            if self.has(|p| matches!(p, CurrentMoment))
                && self.get(1).is_none()
                && (!named_now || self.place_particle(place))
            {
                now.node.span = place.union(self.span());
            }
            return self
                .convert(now, crate::Target::Zone(zone), self.from(start))
                .map(Some);
        }
        if self.has(|r| matches!(r, RelativePrefix(_)))
            && self.get(2).is_some_and(|w| w.alt.unit.is_some())
        {
            return Ok(None);
        }
        if standalone
            && self.has(|p| matches!(p, LeadingRate))
            && !self.has(|p| matches!(p, ClockPrefix | RangeMiddle))
        {
            let start = self.span();
            let at = self.at;
            self.step();
            if let Some(mut day) = self.calendar()? {
                day.node.span = self.from(start);
                return Ok(Some(day));
            }
            if let Some(mut t) = self.clock_value(false)?
                && t.kind() == Kind::Time
            {
                t.node.span = self.from(start);
                return Ok(Some(t));
            }
            self.at = at;
        }
        // A relative date can share a name with a part of the day.
        // A following clock prefix starts a separate time reading.
        if self.has(|p| matches!(p, RelativeDay))
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|p| matches!(p, ClockPrefix)))
        {
            return Ok(None);
        }
        if self.has(|p| matches!(p, Meridiem(_) | ClockPrefix | Night)) {
            self.clock_value(false)
        } else {
            Ok(None)
        }
    }
    fn minutes_after_hour(&mut self, marked: bool, part: bool) -> Option<i32> {
        if self.has(|r| matches!(r, PartSuffix))
            && (marked
                || part
                || self
                    .get(1)
                    .is_some_and(|w| w.alt.has(|r| matches!(r, Meridiem(_) | Night))))
        {
            // The written fraction of the preceding hour takes priority
            // over a city with the same name before a destination.
            self.penalty = self.penalty.saturating_sub(1);
            self.step();
            return Some(30);
        }
        let minute = self.whole_at(0).filter(|m| marked && *m < 60)?;
        let named = self
            .get(1)
            .is_some_and(|w| w.alt.has(|r| matches!(r, ClockMinute)));
        if !named
            && !self
                .token()
                .is_some_and(|t| t.value().is_some() && t.text.len() == 2)
        {
            return None;
        }
        self.step();
        if named {
            // A word completing a clock literal is not a separate
            // reading of the second unit in a duration.
            self.literal_units.insert(self.span());
            self.step();
        }
        Some(minute)
    }
    pub(super) fn place_particle(&self, place: Span) -> bool {
        Span {
            start: place.end,
            end: self.span().start,
        }
        .text(&self.query.text)
        .is_some_and(|s| !s.trim().is_empty())
    }

    // The place suffix can double as the opening of a following
    // question. Include only the shared word in that place's span.
    pub(super) fn shared_zone_suffix(&self) -> Option<Span> {
        let token = self.token()?;
        let (first, _) = token.text.split_once(' ')?;
        (self.has(|p| matches!(p, CurrentMoment))
            && self
                .parser
                .words
                .get(&folded_key(first))?
                .iter()
                .any(|w| matches!(w.sense, Sense::Role(ZoneLast, _))))
        .then(|| Span {
            start: token.span.start,
            end: token
                .span
                .start
                .saturating_add(first.encode_utf16().count()),
        })
    }
    // A relation followed by two named zones introduces the source. With
    // only a single zone it usually introduces a conversion instead.
    fn clock_zone(&mut self, iso: bool) -> Result<(Option<NamedZone>, Span)> {
        let place = if self
            .get(1)
            .is_some_and(|w| w.alt.has(|r| matches!(r, ZoneFirst)))
        {
            2usize
        } else {
            1
        };
        if self.has(|p| matches!(p, Production::Target))
            && self.get(place).is_some_and(|w| w.alt.zone.is_some())
            && self.get(place.saturating_add(1)).is_some_and(|w| {
                w.alt
                    .has(|r| matches!(r, Production::Target | CurrentMoment | ZoneLast))
                    || w.alt.zone.is_some()
            })
        {
            self.step();
            self.penalty = self.penalty.saturating_sub(5000);
        }
        if self.has(|r| matches!(r, ZoneFirst)) && self.get(1).is_some_and(|w| w.alt.zone.is_some())
        {
            self.penalty = self.penalty.saturating_sub(5000);
        }

        let zone = self.zone(iso)?;
        let mut last = self.previous();
        if zone.is_some()
            && let Some(suffix) = self.shared_zone_suffix()
        {
            last = last.union(suffix);
        }
        if zone.is_some()
            && self.has(|r| matches!(r, CurrentMoment))
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|r| matches!(r, Production::Target)))
            && self.get(2).is_some_and(|w| w.alt.zone.is_some())
        {
            self.step();
        }
        if zone.is_some()
            && self.has(|p| matches!(p, Production::Target))
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|r| matches!(r, CurrentMoment)))
        {
            self.step();
        }

        Ok((zone, last))
    }
    // Check the written fields before reducing them to numbers. A group
    // separator can otherwise add the next amount to the minute field.
    fn colon_field(&mut self, fractional: bool) -> Result<i32> {
        let bad = error(Reason::Syntax, self.span());
        let value = self.get(1).ok_or(bad)?;
        let text = &value.token.text;
        let (digits, valid) = text
            .split_once('.')
            .map_or((text.as_str(), true), |(n, tail)| {
                (
                    n,
                    fractional
                        && (1..=9).contains(&tail.len())
                        && tail.bytes().all(|b| b.is_ascii_digit()),
                )
            });
        if self.word().is_none_or(|w| w.space)
            || value.space
            || !valid
            || digits.len() != 2
            || !digits.bytes().all(|b| b.is_ascii_digit())
        {
            return Err(bad);
        }
        self.step();
        let field = self.small_integer().ok_or(bad)?;
        self.step();
        Ok(field)
    }
    pub fn clock_value(&mut self, iso: bool) -> Result<Option<Value>> {
        if self.word().is_none() {
            return Ok(None);
        };
        let start = self.span();
        let saved = self.at;
        let mut before = self.clock_mark();
        let night = self.has(|r| matches!(r, Night));
        if before.is_some() || night {
            self.step()
        }
        let prefix = self
            .word()
            .and_then(|w| w.alt.roles().find(|(p, _)| matches!(p, ClockPrefix)));
        if prefix.is_some() {
            self.step()
        }
        let mut minute = 0;
        let mut second = 0;
        let mut seconds = None;
        let mut fixed = false;
        let mut colon = false;
        let leading_zero = self.token().is_some_and(|t| t.text.starts_with('0'));
        let mut hour = if let Some((role, n)) = self.word().and_then(|w| {
            w.alt
                .roles()
                .find(|(p, _)| matches!(p, ClockHour(_) | HalfClock))
        }) {
            self.step();
            fixed = true;
            if let ClockHour(n) = role {
                i32::from(n)
            } else {
                minute = 30;
                n.unwrap_or_default()
            }
        } else if let Some(n) = self.small_integer().or_else(|| self.whole_at(0)) {
            // Long initial fields occur only in elapsed durations.
            // A bare hour has at most two digits and, optionally, two
            // digits for the minute after the separator.
            let with_colon = self.get(1).is_some_and(|w| w.token.text == ":");
            if let Some(token) = self.token().filter(|t| t.value().is_some()) {
                let digits = &token.text;
                let valid = if with_colon {
                    digits.len() <= 6 && digits.bytes().all(|b| b.is_ascii_digit())
                } else {
                    let (hour, minute) = digits
                        .split_once('.')
                        .map_or((digits.as_str(), None), |(h, m)| (h, Some(m)));
                    (1..=2).contains(&hour.len())
                        && hour.bytes().all(|b| b.is_ascii_digit())
                        && minute
                            .is_none_or(|m| m.len() == 2 && m.bytes().all(|b| b.is_ascii_digit()))
                };
                if !valid {
                    self.at = saved;
                    return Ok(None);
                }
            }
            if let Some((_, digits)) = self.token().and_then(|t| t.text.split_once('.')) {
                minute = digits.parse().unwrap_or_default()
            }
            self.step();
            if self.is(":") {
                colon = true;
                minute = self.colon_field(false)?;
                if self.is(":") {
                    seconds = self.get(1).and_then(|w| w.token.value()).cloned();
                    second = self.colon_field(true)?;
                }
            }
            n
        } else {
            self.at = saved;
            return Ok(None);
        };
        if !colon
            && !fixed
            && self.has(|r| matches!(r, ClockSuffix))
            && self.has(|r| matches!(r, Ordinal))
            && self.get(1).is_some_and(|w| w.token.value().is_some())
            && self
                .get(2)
                .is_some_and(|w| w.alt.has(|r| matches!(r, Percentage)))
        {
            self.at = saved;
            return Ok(None);
        }
        let suffix = self
            .word()
            .and_then(|w| w.alt.roles().find(|(p, _)| matches!(p, ClockSuffix)));
        if suffix.is_some() {
            self.step()
        }
        let marked = suffix.is_some() || prefix.is_some();
        if !colon
            && !fixed
            && let Some(m) = self.minutes_after_hour(marked, before.is_some())
        {
            minute = m;
        }
        if before.is_none()
            && !night
            && let Some(mark) = self.clock_mark()
        {
            before = Some(mark);
            self.step()
        }
        let night = if !night && before.is_none() && self.has(|r| matches!(r, Night)) {
            self.step();
            true
        } else {
            night
        };
        if !fixed && !colon && !marked && before.is_none() && !night {
            self.at = saved;
            return Ok(None);
        }
        let shift = suffix
            .and_then(|(_, n)| n)
            .or_else(|| prefix.and_then(|(_, n)| n))
            .unwrap_or_default();
        if shift != 0 && (1..=12).contains(&hour) && !leading_zero && !fixed {
            hour = if before.is_some() || night {
                hour.saturating_add(shift)
                    .saturating_sub(1)
                    .rem_euclid(12)
                    .saturating_add(1)
            } else {
                hour.rem_euclid(12).saturating_add(shift).rem_euclid(24)
            }
        }
        if night {
            before = Some(hour.rem_euclid(12) < 6);
        }
        let mut invalid_half_day = false;
        if let Some(am) = before {
            let full = hour.rem_euclid(12).saturating_add(if am { 0 } else { 12 });
            invalid_half_day = full != hour && !(1..=12).contains(&hour);
            hour = full;
        }

        let day_adjacent = previous_day(self, saved);
        // A conversion or a second place is outside the clock literal.
        // Keep it out of the diagnostic even if it identifies the source.
        let mut literal = self.from(start);
        if before.is_some()
            && suffix.is_some()
            && (saved != 0 || self.word().is_some())
            && let Some([.., digits, word]) = self.words.get(..self.at)
            && digits.token.value().is_some()
            && (word.alt.has(|r| matches!(r, Ordinal))
                || self.word().is_some_and(|w| w.alt.zone.is_some())
                    && self
                        .parser
                        .entries(&folded_key(&word.token.text))
                        .next()
                        .is_some())
            && self
                .parser
                .words
                .get(&folded_key(&word.token.text))
                .is_some_and(|ws| ws.iter().any(|w| matches!(w.sense, Sense::Role(Ignore, _))))
        {
            literal.end = digits.token.span.end;
        }
        let explicit_target = self.has(|r| matches!(r, Production::Target))
            && !self.has(|r| matches!(r, ZoneFirst))
            && !self
                .get(2)
                .is_some_and(|w| w.alt.has(|r| matches!(r, ZoneLast)))
            && self.zone_follows();
        let timestamp = self.words.get(..saved).is_some_and(|prefix| match prefix {
            [.., marker] if marker.alt.has(|p| matches!(p, TimeSeparator)) => true,
            [.., year, first, _, second, _] => {
                year.token.text.len() == 4
                    && year.token.value().is_some()
                    && first.token.text == "-"
                    && second.token.text == "-"
            }
            _ => false,
        });
        // An elapsed field after a relative duration has no source
        // place. A following place converts the resulting moment.
        let bare = colon && !iso && before.is_none() && prefix.is_none() && suffix.is_none();
        let (zone, last) = if self.elapsed
            && bare
            && self
                .words
                .first()
                .is_some_and(|w| w.alt.has(|p| matches!(p, RelativePrefix(_))))
        {
            (None, self.previous())
        } else {
            self.clock_zone(timestamp)?
        };
        if zone.is_none()
            && self.has(|r| matches!(r, CurrentMoment))
            && self.asks_amount()
            && colon
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|r| matches!(r, Production::Target)))
            && self.get(2).is_some_and(|w| w.alt.zone.is_some())
        {
            literal = literal.union(self.span());
        }
        let span = start.union(last);
        let clock_span = if explicit_target || zone.is_none() {
            literal
        } else {
            span
        };
        if invalid_half_day {
            return Err(error(Reason::InvalidNumber, clock_span));
        }
        let previous = saved.checked_sub(1).and_then(|i| self.words.get(i));
        let open = bare && zone.is_none();
        let ending_interval = previous.is_some_and(|w| {
            w.alt.has(|p| matches!(p, RangeMiddle))
                || w.token.text == "-"
                    && saved
                        .checked_sub(2)
                        .and_then(|i| self.words.get(i))
                        .is_some_and(|n| {
                            n.token.value().is_some()
                                || n.alt
                                    .has(|r| matches!(r, Meridiem(_) | ClockHour(_) | ClockSuffix))
                        })
        });
        let stated = open
            && !ending_interval
            && !day_adjacent
            && !self.has(|r| matches!(r, TargetForm))
            && self.unit().is_some_and(|s| self.starts_with_duration(s));
        let interval = self.range_start
            || self.has(|r| matches!(r, RangeStartSuffix))
            || self.has(|r| matches!(r, RangeMiddle))
                && self.get(1).is_some_and(|w| w.token.value().is_some())
                && self.get(2).is_some_and(|w| w.token.text == ":");
        let destination = self.zone_follows()
            && (self.has(|p| matches!(p, Production::Target | ZoneFirst))
                || self.token().is_some_and(|w| self.converts(w)));
        if minute >= 60 || second >= 60 || (interval || destination) && hour >= 24 {
            return Err(error(
                Reason::InvalidNumber,
                if stated {
                    span.union(self.span())
                } else {
                    clock_span
                },
            ));
        }
        // A list of units after the fields names a compound target.
        // A single unit specifies the scale of the fields themselves.
        let list = stated
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|r| matches!(r, TargetList)))
            && self
                .unit_after(2)
                .is_some_and(|s| self.starts_with_duration(s));
        if stated && !list {
            let numerator = integer(
                i64::from(hour)
                    .saturating_mul(3600)
                    .saturating_add(i64::from(minute).saturating_mul(60)),
            )
            .add(seconds.unwrap_or_default());
            let amount = numerator
                .checked_div(&integer(3600))
                .ok_or_else(|| incompatible(span))?;
            let units = self.read_units(false, false)?;
            let value = if unitcast_number::finite_decimal(&amount).is_some() {
                Value::number(amount, span)
            } else {
                self.binary(
                    Operator::Divide,
                    Value::number(Fraction::from_integer(amount.numer().clone()), span),
                    Value::number(Fraction::from_integer(amount.denom().clone()), span),
                )?
            };
            return self
                .attach(value, units.list, false, &units.count)
                .map(Some);
        }
        let slash = self.is("/") || self.has(|r| matches!(r, JoinUnits));
        let per = slash
            && !self.has(|p| matches!(p, Production::Target))
            && self.get(1).is_some_and(|w| w.alt.unit.is_some());
        let target = !(1..=2).any(|i| {
            self.get(i)
                .is_some_and(|w| w.alt.has(|p| matches!(p, RangeEndSuffix)))
        }) && (self.has(|r| matches!(r, TargetForm))
            || self.has(|r| matches!(r, Production::Target))
                && self.get(1).is_some_and(|w| w.alt.unit.is_some()));
        let start_duration = previous.is_some_and(|w| {
            matches!(w.token.text.as_str(), "*" | "/")
                || w.alt.has(|p| matches!(p, Lasting))
                || w.alt.has(|p| {
                    matches!(p, Production::Target) && !w.alt.has(|r| matches!(r, RangeMiddle))
                })
                || w.token.text == "-"
                    && saved
                        .checked_sub(2)
                        .and_then(|i| self.words.get(i))
                        .is_some_and(|v| v.alt.unit.is_some())
        });
        let elapsed = open
            && !day_adjacent
            && (self.elapsed && !ending_interval && !interval
                || hour >= 24
                || per
                || slash
                || self.is("*")
                || target
                    && !previous.is_some_and(|w| {
                        w.token.text == "-" || w.alt.has(|p| matches!(p, RangeMiddle))
                    })
                || list
                || start_duration);
        if open
            && let Some([middle @ .., ask, _, end]) = self.words.get(self.at..)
            && middle
                .iter()
                .all(|w| w.alt.has(|r| matches!(r, UnitFirst | RangeEndSuffix)))
            && ask.alt.has(|r| matches!(r, UnitQuestion))
            && end.alt.has(|r| matches!(r, RangeEndSuffix))
        {
            // A question about a deadline cannot become the second
            // term of a sum, even if its suffix also marks a rate.
            if previous.is_some_and(|w| w.token.text == "+") {
                return Err(error(Reason::Syntax, ask.token.span));
            }
            if elapsed {
                return Err(incompatible(span.union(end.token.span)));
            }
        }
        if elapsed {
            let short = seconds.is_none()
                && (hour >= 24
                    || per
                        && self
                            .unit_after(1)
                            .is_some_and(|u| !self.starts_with_duration(u)));
            let mut fields = vec![integer(i64::from(hour)), integer(i64::from(minute))];
            fields.extend(seconds);
            let mut duration = self.duration(span, &fields, short)?;
            // A bare part can complete one quantity, not a sum of fields.
            if matches!(duration.node.kind, Expr::Binary(..))
                && self.token().is_some_and(|t| t.value().is_some())
                && self.get(1).is_none()
            {
                return Err(self.failure(Reason::MissingOperator));
            }
            if per {
                self.step();
                let units = self.read_units(false, true)?;
                duration = self.per_unit(duration, units.list)?
            }
            return Ok(Some(duration));
        }
        let time =
            clock(hour, minute, second).ok_or_else(|| error(Reason::InvalidNumber, clock_span))?;
        let mut value = Value::new(Expr::Time(time, zone), clock_span, Shape::of(Kind::Time));
        // With a place already named before the clock, the place
        // after it is a destination outside the clock's source span.
        if saved > 0 && self.words.first().is_some_and(|w| w.alt.zone.is_some()) {
            value.node.span = literal;
        }
        // An initial word asking for the time is outside an
        // interval whose hours are marked by trailing particles.
        if prefix.is_some()
            && !colon
            && self.has(|p| matches!(p, RangeStartSuffix))
            && let Some([mark, digits, ..]) = self.words.get(saved..)
            && mark.alt.has(|p| matches!(p, CurrentMoment))
            && digits.token.value().is_some()
        {
            value.node.span.start = digits.token.span.start;
        }
        let repeated_suffix = suffix.is_some()
            && colon
            && saved
                .checked_sub(1)
                .and_then(|i| self.words.get(i))
                .is_some_and(|w| w.alt.has(|r| matches!(r, RangeMiddle)))
            && saved
                .checked_sub(2)
                .and_then(|i| self.words.get(i))
                .is_some_and(|w| w.alt.has(|r| matches!(r, ClockSuffix)));
        if repeated_suffix || prefix.is_some() && (colon || shift != 0) {
            self.penalty = self.penalty.saturating_sub(2100);
        }
        // The introductory word belongs to the colon clock literal.
        // It is not an extra source zone or an amount in this reading.
        if saved == 0 && prefix.is_some() && colon {
            self.literal_units.insert(start);
        }
        // Break ties between a clock marker and a place sharing its spelling.
        if saved == 0 && (prefix.is_some() || before.is_some()) {
            self.penalty = self.penalty.saturating_sub(1);
        }
        value.shifted = (1..12).contains(&shift);

        value.explicit_half = before.is_some();
        Ok(Some(value))
    }
}

fn previous_day(reader: &Reader<'_>, saved: usize) -> bool {
    if saved
        .checked_sub(1)
        .and_then(|i| reader.words.get(i))
        .is_some_and(|w| matches!(w.token.text.as_str(), "+" | "-" | "*" | "/"))
    {
        return false;
    }
    reader.words.iter().take(saved).rev().take(6).any(|w| {
        w.alt.has(|p| matches!(p, RelativeDay | TimeSeparator))
            || w.alt
                .uses
                .iter()
                .any(|s| matches!(s, crate::lexicon::Sense::Month(_)))
    }) || saved >= 5
        && saved
            .checked_sub(2)
            .and_then(|i| reader.words.get(i))
            .is_some_and(|w| w.token.text == "-")
}
