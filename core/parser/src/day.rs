//! A relative day is determined in the requested zone. The difference
//! between zones instead compares local noon on one civil date.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;

impl Reader<'_> {
    pub fn day_question(&mut self) -> Result<Option<Value>> {
        if self.has(|p| matches!(p, ZoneDifference)) {
            return self.zone_difference().map(Some);
        }
        let start = self.span();
        let saved = self.at;
        let limit = if saved == 0 { 5 } else { 1 };
        let possible = self
            .words
            .iter()
            .skip(saved)
            .take(limit)
            .any(|word| word.alt.has(|p| matches!(p, RelativeDay)));
        if !possible {
            return Ok(None);
        }
        let answer = self.day_in_place(saved, start)?;
        if answer.is_none() {
            self.at = saved;
        }
        Ok(answer)
    }

    // A day, a place and words for the time can occur in either order.
    // A relative day inside a calculation still belongs to the calculation.
    fn day_in_place(&mut self, saved: usize, start: Span) -> Result<Option<Value>> {
        let mut day = None;
        let mut place = None;
        let mut timed = false;
        for _ in 0..5 {
            let before = self.at;
            if self.at > saved && self.has(|p| matches!(p, ReverseScale)) {
                self.step();
            }
            let offset = self.word().and_then(|w| {
                w.alt
                    .roles()
                    .find_map(|(r, n)| matches!(r, RelativeDay).then_some(n))
            });
            if day.is_none()
                && let Some(offset) = offset
            {
                day = Some((self.span(), offset));
                self.step();
            } else if self.has(|r| matches!(r, CurrentMoment)) {
                timed = true;
                self.step();
            } else if place.is_none() {
                self.skip_role(|r| matches!(r, Production::Target));
                let zone_word = self.has(|p| matches!(p, ZoneFirst))
                    || self
                        .get(1)
                        .is_some_and(|w| w.alt.has(|p| matches!(p, ZoneLast)));
                place = self.zone(false).map_err(|mut e| {
                    e.span = start.union(e.span);
                    e
                })?;
                if place.is_none() {
                    self.at = before;
                    break;
                }
                timed |= zone_word;
            } else {
                self.at = before;
                break;
            }
        }
        let Some((asked, offset)) = day else {
            return Ok(None);
        };
        let initial = saved
            .checked_sub(1)
            .and_then(|n| self.words.get(n))
            .is_none_or(|w| w.token.text == "(");
        let delta = offset.unwrap_or_default();
        let complete = self.word().is_none_or(|w| {
            w.token.text == ")"
                || place.is_some() && w.alt.has(|p| matches!(p, Production::Target | Epoch))
        });
        if !initial || !complete || timed && delta != 0 {
            return Ok(None);
        }
        // Next to a word for the time the name of today asks for the time.
        // The word for the date has no offset and still asks for the date.
        let value = if timed && offset.is_some() {
            self.reference(asked, false)?
        } else {
            let here = self.home();
            self.relative_day(asked, delta, place.as_ref().unwrap_or(&here))?
        };
        let Some(zone) = place else {
            return Ok(Some(value));
        };
        self.convert(value, crate::Target::Zone(zone), self.from(start))
            .map(Some)
    }

    fn relative_day(&self, asked: Span, offset: i32, place: &NamedZone) -> Result<Value> {
        let date = jiff::Span::new()
            .try_days(offset)
            .ok()
            .and_then(|delta| self.now_at(place).ok()?.date().checked_add(delta).ok())
            .ok_or_else(|| error(Reason::InvalidNumber, asked))?;
        Ok(Value::new(Expr::Date(date), asked, Shape::of(Kind::Date)))
    }

    fn zone_difference(&mut self) -> Result<Value> {
        let start = self.span();
        self.step();
        self.skip_role(|p| matches!(p, ZoneOpening));
        let first = self
            .zone(false)?
            .ok_or_else(|| error(Reason::Syntax, start))?;
        self.skip_role(|p| matches!(p, ZoneConnector));
        let second = self
            .zone(false)?
            .ok_or_else(|| error(Reason::Syntax, start))?;
        let span = self.from(start);
        let noon = self.now_at(&self.home())?.date().at(12, 0, 0, 0);
        let local = |zone: NamedZone| -> Result<_> {
            let tz = self
                .query
                .zones
                .resolve(&zone.id)
                .ok_or_else(|| incompatible(span))?;
            let when = noon
                .to_zoned_datetime(tz)
                .map_err(|_| incompatible(span))?
                .timestamp();
            Ok((
                when,
                Value::new(Expr::Moment(noon, zone), span, Shape::of(Kind::Moment)),
            ))
        };
        let (a, first) = local(first)?;
        let (b, second) = local(second)?;
        let (later, earlier) = if a <= b {
            (second, first)
        } else {
            (first, second)
        };
        self.moment_operation(Operator::Subtract, later, earlier)
    }
}
