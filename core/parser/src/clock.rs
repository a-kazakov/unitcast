//! A colon can join fields of a clock reading or of a duration.
use crate::{algebra::*, grammar::Reader, search::Result, *};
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
            && let Some(hour) = self.whole_at(1)
            && self.get(2).is_none_or(|w| w.alt.unit.is_none())
        {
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
    fn starts_with_duration(&self, unit: &UnitSpelling) -> bool {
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
    /// A written clock prefix also serves as a relation in many languages.
    /// Try its clock reading before taking an operator or the end of a range.
    pub fn leading_clock(&mut self) -> Result<Option<Value>> {
        if self.default(|p| matches!(p, Calendar))
            && self.has(|p| matches!(p, Meridiem(_) | ClockPrefix | Night))
        {
            self.clock_value(false)
        } else {
            Ok(None)
        }
    }
    pub fn clock_value(&mut self, iso: bool) -> Result<Option<Value>> {
        let Some(word) = self.word() else {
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
        let mut hour = if let Some((role, n)) = word
            .alt
            .roles()
            .find(|(p, _)| matches!(p, ClockHour(_) | HalfClock))
        {
            self.step();
            fixed = true;
            if let ClockHour(n) = role {
                i32::from(n)
            } else {
                minute = 30;
                n.unwrap_or_default()
            }
        } else if let Some(n) = self.small_integer().or_else(|| self.whole_at(0)) {
            if let Some((_, digits)) = self.token().and_then(|t| t.text.split_once('.')) {
                minute = digits.parse().unwrap_or_default()
            }
            self.step();
            if self.take(":") {
                colon = true;
                minute = self
                    .small_integer()
                    .ok_or_else(|| self.failure(Reason::Syntax))?;
                self.step();
                if self.take(":") {
                    seconds = self.token().and_then(Token::value).cloned();
                    second = self
                        .small_integer()
                        .ok_or_else(|| self.failure(Reason::Syntax))?;
                    self.step();
                }
            }
            n
        } else {
            self.at = saved;
            return Ok(None);
        };
        let suffix = self
            .word()
            .and_then(|w| w.alt.roles().find(|(p, _)| matches!(p, ClockSuffix)));
        if suffix.is_some() {
            self.step()
        }
        if !fixed
            && !colon
            && prefix.is_none()
            && suffix.is_none()
            && before.is_none()
            && !night
            && !self.has(|r| matches!(r, Meridiem(_) | Night))
        {
            self.at = saved;
            return Ok(None);
        }
        if suffix.is_some() && self.has(|r| matches!(r, PartSuffix)) {
            self.step();
            minute = 30
        }
        if suffix.is_some()
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|r| matches!(r, ClockMinute)))
            && let Some(m) = self.whole_at(0)
        {
            self.step();
            self.step();
            minute = m
        }
        let shift = prefix.or(suffix).and_then(|(_, n)| n).unwrap_or_default();
        if shift != 0 && hour <= 12 && (!colon || !leading_zero) {
            hour = hour.saturating_add(shift).rem_euclid(24)
        }
        if let Some(mark) = self.clock_mark() {
            before = Some(mark);
            self.step()
        }
        if night || self.has(|r| matches!(r, Night)) {
            if !night {
                self.step();
            }
            before = Some(!(6..12).contains(&hour))
        }
        if let Some(am) = before {
            if am && hour == 12 {
                hour = 0
            } else if !am && hour < 12 && hour != 0 {
                hour = hour.saturating_add(12)
            } else if am && hour > 12 || !am && hour == 0 {
                return Err(error(Reason::InvalidNumber, self.from(start)));
            }
        }
        if self.has(|p| matches!(p, Production::Target))
            && self.get(1).is_some_and(|w| w.alt.zone.is_some())
            && self
                .get(2)
                .is_some_and(|w| w.alt.has(|r| matches!(r, Production::Target)))
        {
            self.step()
        }
        let day_adjacent = previous_day(self, saved);
        let zone = self.zone(iso || day_adjacent)?;
        let span = self.from(start);
        let previous = saved.checked_sub(1).and_then(|i| self.words.get(i));
        let open = colon
            && !iso
            && zone.is_none()
            && before.is_none()
            && prefix.is_none()
            && suffix.is_none();
        let stated = open
            && !day_adjacent
            && !self.has(|r| matches!(r, TargetForm))
            && self.unit().is_some_and(|s| self.starts_with_duration(s));
        if minute >= 60 || second >= 60 {
            return Err(error(
                Reason::InvalidNumber,
                if stated {
                    span.union(self.span())
                } else {
                    span
                },
            ));
        }
        if stated {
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
        let target = !self
            .get(2)
            .is_some_and(|w| w.alt.has(|p| matches!(p, RangeEndSuffix)))
            && (self.has(|r| matches!(r, TargetForm))
                || self.has(|r| matches!(r, Production::Target))
                    && self.get(1).is_some_and(|w| w.alt.unit.is_some()));
        let start_duration = previous.is_some_and(|w| {
            matches!(w.token.text.as_str(), "*" | "/" | "+")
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
        if open
            && !day_adjacent
            && (hour >= 24
                || per
                || slash
                || self.is("*")
                || target
                    && !previous.is_some_and(|w| {
                        w.token.text == "-" || w.alt.has(|p| matches!(p, RangeMiddle))
                    })
                || start_duration)
        {
            let short = seconds.is_none()
                && (hour >= 24
                    || per
                        && self
                            .unit_after(1)
                            .is_some_and(|u| !self.starts_with_duration(u)));
            let mut fields = vec![integer(i64::from(hour)), integer(i64::from(minute))];
            fields.extend(seconds);
            let mut duration = self.duration(span, &fields, short)?;
            if per {
                self.step();
                let units = self.read_units(false, true)?;
                duration = self.per_unit(duration, units.list)?
            }
            return Ok(Some(duration));
        }
        let time = clock(hour, minute, second).ok_or_else(|| error(Reason::InvalidNumber, span))?;
        let mut value = Value::new(Expr::Time(time, zone), span, Shape::of(Kind::Time));
        value.shifted = shift != 0;
        value.explicit_half = before.is_some();
        Ok(Some(value))
    }
}

fn previous_day(reader: &Reader<'_>, saved: usize) -> bool {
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
