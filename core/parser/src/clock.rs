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
pub(super) struct ClockStart {
    hour_at: usize,
    before: Option<bool>,
    night: bool,
    prefix: Option<i32>,
}

impl Reader<'_> {
    fn zone_at(&self, mut i: usize, iso: bool) -> Result<Option<(NamedZone, usize)>> {
        let Some(first) = self.get(i) else {
            return Ok(None);
        };
        let start = first.token.span;
        let zones = &self.parser.data.zones;
        let next = i.saturating_add(1);
        if first.alt.has(|p| matches!(p, ZoneFirst))
            && self.get(next).is_some_and(|w| w.alt.zone.is_some())
        {
            i = next;
        }
        let initial = self.get(i).and_then(|w| w.alt.zone.as_ref());
        if initial.is_some() {
            i = i.saturating_add(1);
            if self.has_at(i, |p| matches!(p, ZoneLast)) {
                i = i.saturating_add(1);
            }
        } else if iso && first.alt.has(|p| matches!(p, ZeroOffset)) {
            return Ok(Some((zones.name_of("+00:00"), next)));
        } else if !iso {
            return Ok(None);
        }
        let digits = i.saturating_add(1);
        let after = digits.saturating_add(1);
        if let Some(sign) = self
            .get(i)
            .filter(|w| !w.space && matches!(w.token.text.as_str(), "+" | "-"))
            && self
                .get(digits)
                .is_some_and(|w| !w.space && w.token.text.len() <= 2)
            && let Some(hour) = self.whole_at(digits)
            && self.get(after).is_none_or(|w| w.alt.unit.is_none())
            && initial.is_none_or(|name| {
                self.query.zones.resolve(&name.id).is_some_and(|zone| {
                    let now = self.query.now;
                    zone.to_offset(now).seconds() == 0
                        && zone.preceding(now).next().is_none()
                        && zone.following(now).next().is_none()
                })
            })
        {
            i = after;
            let minute = if self.get(i).is_some_and(|w| w.token.text == ":") {
                i = i.saturating_add(1);
                let n = self.whole_at(i).ok_or_else(|| {
                    error(Reason::Syntax, self.get(i).map_or(start, |w| w.token.span))
                })?;
                i = i.saturating_add(1);
                n
            } else {
                0
            };
            if hour > 18 || minute >= 60 || hour == 18 && minute > 0 {
                let end = self
                    .get(i.saturating_sub(1))
                    .map_or(start, |w| w.token.span);
                return Err(error(Reason::InvalidNumber, start.union(end)));
            }
            let id = format!("{}{hour:02}:{minute:02}", sign.token.text);
            return Ok(Some((zones.name_of(&id), i)));
        }
        Ok(initial.map(|name| (name.clone(), i)))
    }
    pub fn zone(&mut self, iso: bool) -> Result<Option<NamedZone>> {
        let Some((zone, end)) = self.zone_at(0, iso)? else {
            return Ok(None);
        };
        if self.has_at(end.saturating_sub(1), |p| matches!(p, ZoneLast)) {
            self.penalty = self.penalty.saturating_sub(crate::weights::CLOCK_TIE);
        }
        self.at = self.at.saturating_add(end);
        Ok(Some(zone))
    }
    pub(super) fn duration(
        &mut self,
        span: Span,
        digits: &[Fraction],
        short: bool,
    ) -> Result<Value> {
        let mut output = None;
        let zero = digits.iter().all(Zero::is_zero);
        let data = &self.parser.data;
        let mut unit = data.clock.as_str();
        for (index, n) in digits.iter().enumerate() {
            if index != 0 || short {
                unit = data
                    .units
                    .get(unit)
                    .and_then(|u| u.part.as_deref())
                    .ok_or_else(|| incompatible(span))?;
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
    pub fn duration_dimension(&self) -> Option<&Dimension> {
        let data = &self.parser.data;
        Some(&data.units.get(&data.clock)?.dimension)
    }
    pub fn duration_unit(&self, id: &str) -> bool {
        let unit = self.parser.data.units.get(id);
        unit.is_some_and(|u| self.duration_dimension() == Some(&u.dimension))
    }
    pub fn starts_with_duration(&self, unit: &UnitSpelling) -> bool {
        matches!(unit.reading.factors.first(),Some((id,1)) if self.duration_unit(id))
    }
    fn clock_mark(&self, index: usize) -> Option<bool> {
        self.get(index)?.alt.roles().find_map(|(r, _)| match r {
            Meridiem(before) => Some(before),
            _ => None,
        })
    }
    pub fn zone_follows(&self) -> bool {
        let place = |n| self.get(n).is_some_and(|w| w.alt.zone.is_some());
        place(1) || self.has_at(1, |r| matches!(r, Production::Target | ZoneFirst)) && place(2)
    }

    /// A question about the time may stand between a moment and its
    /// destination or after a named place.
    pub fn time_question(&self, left: &Value) -> bool {
        left.moment()
            && self.has(|p| matches!(p, CurrentMoment))
            && (self.zone_follows()
                || match &left.node.kind {
                    Expr::SourceZone(..) | Expr::AtZone(..) => true,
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
        let leading = standalone && self.has(|p| matches!(p, LeadingRate));
        let prefix = self.has(|p| matches!(p, ClockPrefix));
        let weekday = (prefix || leading)
            && self.get(1).is_some_and(|w| {
                w.alt.has(|p| matches!(p, WeekdayShift(_) | WeekOffset(_)))
                    || w.alt.uses.iter().any(|s| matches!(s, Sense::Weekday(_)))
            });
        let relative = self.has(|r| matches!(r, RelativePrefix(_)))
            && self.get(2).is_some_and(|w| w.alt.unit.is_some());
        let standalone_rate =
            leading && !prefix && !relative && !self.has(|r| matches!(r, RangeMiddle));
        if weekday || standalone_rate {
            let start = self.span();
            let at = self.at;
            self.step();
            let mut reading = self.calendar()?;
            if reading.is_none() && standalone_rate {
                reading = self.clock_value(false)?.filter(|t| t.kind() == Kind::Time);
            }
            if let Some(mut value) = reading {
                value.node.span = self.from(start);
                return Ok(Some(value));
            }
            self.at = at;
        }
        if relative
            || self.has(|p| matches!(p, RelativeDay))
                && self.has_at(1, |p| matches!(p, ClockPrefix))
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
            && (marked || part || self.has_at(1, |r| matches!(r, Meridiem(_) | Night)))
        {
            // The written fraction of the preceding hour takes priority
            // over a city with the same name before a destination.
            self.penalty = self.penalty.saturating_sub(crate::weights::CLOCK_TIE);
            self.step();
            return Some(30);
        }
        let minute = self.whole_at(0).filter(|m| marked && *m < 60)?;
        let named = self.has_at(1, |r| matches!(r, ClockMinute));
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
    // The place suffix can double as the opening of a following
    // question. Include only the shared word in that place's span.
    pub(super) fn shared_zone_suffix(&self) -> Option<Span> {
        let token = self.token()?;
        let (first, _) = token.text.split_once(' ')?;
        (self.has(|p| matches!(p, CurrentMoment))
            && self
                .parser
                .role_in(&folded_key(first), |p| matches!(p, ZoneLast)))
        .then(|| Span {
            start: token.span.start,
            end: token
                .span
                .start
                .saturating_add(first.encode_utf16().count()),
        })
    }
    /// An introduced place belongs to the clock only when another
    /// destination follows it. An unmarked place names the source.
    pub(super) fn clock_zone(&mut self, iso: bool) -> Result<(Option<NamedZone>, Span)> {
        let mut source = false;
        if self.has(|p| matches!(p, Production::Target))
            && let Some((_, mut i)) = self.zone_at(1, false)?
        {
            while self.has_at(i, |p| {
                matches!(p, Production::Target | CurrentMoment | ZoneFirst | ZoneLast)
            }) && self.get(i).is_some_and(|w| w.alt.zone.is_none())
            {
                i = i.saturating_add(1);
            }
            source = self.get(i).is_some_and(|w| w.alt.zone.is_some());
        }
        if source {
            self.step();
        }
        if source || self.has(|r| matches!(r, ZoneFirst)) && self.zone_follows() {
            self.penalty = self.penalty.saturating_sub(crate::weights::EXPLICIT_ZONE);
        }
        let zone = self.zone(iso)?;
        let mut last = self.previous();
        if zone.is_some()
            && let Some(suffix) = self.shared_zone_suffix()
        {
            last = last.union(suffix);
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
    // Periods and prefixes can also be complete words in their own right.
    // They introduce a clock only together with an hour.
    pub fn clock_at(&self, index: usize) -> Option<ClockStart> {
        let before = self.clock_mark(index);
        let night = self.get(index)?.alt.has(|r| matches!(r, Night));
        let field = index.saturating_add(usize::from(before.is_some() || night));
        let prefix = self
            .get(field)?
            .alt
            .roles()
            .find_map(|(p, n)| matches!(p, ClockPrefix).then_some(n.unwrap_or_default()));
        let hour_at = field.saturating_add(usize::from(prefix.is_some()));
        let w = self.get(hour_at)?;
        let clock = w.numeric() || w.alt.has(|p| matches!(p, ClockHour(_) | HalfClock));
        clock.then_some(ClockStart {
            hour_at,
            before,
            night,
            prefix,
        })
    }
    pub fn place_before_clock(&self, index: usize) -> bool {
        let Ok(Some((_, end))) = self.zone_at(index, false) else {
            return false;
        };
        let joined = self.has_at(end, |p| matches!(p, Infix(..)));
        self.clock_at(end.saturating_add(usize::from(joined)))
            .is_some()
    }
    pub fn source_clock(&mut self) -> Result<Value> {
        let start = self.span();
        let zone = self.zone(false)?;
        self.skip_role(|p| matches!(p, Infix(..)));
        let mut value = self
            .read_clock(true, zone)
            .map_err(|mut e| {
                if e.reason == Reason::InvalidNumber {
                    e.span = start.union(e.span);
                }
                e
            })?
            .ok_or_else(|| error(Reason::UnknownWord, start))?;
        value.node.span = self.from(start);
        Ok(value)
    }
    pub fn clock_value(&mut self, iso: bool) -> Result<Option<Value>> {
        self.read_clock(iso, None)
    }
    fn read_clock(&mut self, iso: bool, source: Option<NamedZone>) -> Result<Option<Value>> {
        let Some(head) = self.clock_at(0) else {
            return Ok(None);
        };
        let start = self.span();
        let saved = self.at;
        self.at = saved.saturating_add(head.hour_at);
        let (mut before, night, prefix) = (head.before, head.night, head.prefix);
        // A word that marks an hour can also connect or introduce dates.
        if prefix.is_some() && self.starts_date()? {
            self.at = saved;
            return Ok(None);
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
            && self.has_at(2, |r| matches!(r, Percentage))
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
            && let Some(mark) = self.clock_mark(0)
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
        let shift = suffix.and_then(|(_, n)| n).or(prefix).unwrap_or_default();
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
        let literal = self.from(start);
        let explicit_target = self.has(|r| matches!(r, Production::Target))
            && !self.has(|r| matches!(r, ZoneFirst))
            && !self.has_at(2, |r| matches!(r, ZoneLast))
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
        let relative_part = bare && self.relative_amount;
        let (zone, last) = if source.is_some() || relative_part {
            (source, self.previous())
        } else {
            self.clock_zone(timestamp)?
        };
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
            && self.has_at(1, |r| matches!(r, TargetList))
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
        let target = !(1..=2).any(|i| self.has_at(i, |p| matches!(p, RangeEndSuffix)))
            && (self.has(|r| matches!(r, TargetForm))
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
            && (relative_part
                || self.elapsed && !ending_interval && !interval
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
        // A countdown supplies an endpoint, even when an operator
        // follows the question. It cannot become elapsed clock fields.
        if elapsed
            && let Some(rest) = self.words.get(self.at..)
            && let Some([ask, _, end, ..]) = rest.get(
                rest.iter()
                    .take_while(|w| w.alt.has(|r| matches!(r, UnitFirst | RangeEndSuffix)))
                    .count()..,
            )
            && ask.alt.has(|r| matches!(r, UnitQuestion))
            && end.alt.has(|r| matches!(r, RangeEndSuffix))
        {
            return Err(incompatible(span.union(end.token.span)));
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
        let mut value = Value::new(Expr::Time(time), clock_span, Shape::of(Kind::Time))
            .local(zone, clock_span)?;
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
        let previous = self.words.get(..saved).unwrap_or_default();
        let repeated_suffix = suffix.is_some()
            && colon
            && matches!(previous, [.., clock, connector] if clock.alt.has(|r| matches!(r, ClockSuffix))
                && connector.alt.has(|r| matches!(r, RangeMiddle)));
        if repeated_suffix || prefix.is_some() && (colon || shift != 0) {
            self.penalty = self.penalty.saturating_sub(crate::weights::CLOCK_MARKERS);
        }
        // The introductory word belongs to the colon clock literal.
        // It is not an extra source zone or an amount in this reading,
        // unless it is an article with the spelling of a place.
        let or_place = self.words.get(saved).is_some_and(|w| w.alt.or_place);
        if saved == 0 && prefix.is_some() && colon && !or_place {
            self.literal_units.insert(start);
        }
        // Break ties between a clock marker and a place sharing its spelling.
        if saved == 0 && (prefix.is_some() || before.is_some()) {
            self.penalty = self.penalty.saturating_sub(crate::weights::CLOCK_TIE);
        }
        value.shifted = (1..12).contains(&shift);

        value.explicit_half = before.is_some();
        Ok(Some(value))
    }
}

fn previous_day(reader: &Reader<'_>, saved: usize) -> bool {
    let prior = reader.words.get(..saved).unwrap_or_default();
    if matches!(prior, [.., w] if matches!(w.token.text.as_str(), "+" | "-" | "*" | "/")) {
        return false;
    }
    prior.iter().rev().take(6).any(|w| {
        w.alt.has(|p| matches!(p, RelativeDay | TimeSeparator))
            || w.alt
                .uses
                .iter()
                .any(|s| matches!(s, Sense::Month(_) | Sense::Weekday(_)))
    }) || matches!(prior, [.., _, _, _, mark, _] if mark.token.text == "-")
}
