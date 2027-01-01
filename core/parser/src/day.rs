//! A named date is determined in the requested zone. The difference
//! between zones instead compares local noon on one civil date.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;

impl Reader<'_> {
    pub fn day_question(&mut self) -> Result<Option<Value>> {
        if self.has(|p| matches!(p, ZoneDifference)) {
            return self.zone_difference().map(Some);
        }
        let start = self.span();
        if self.has(|p| matches!(p, WeekdayQuestion)) {
            self.step();
            let moment = self.expression(CONVERSION)?;
            if matches!(moment.node.kind, Expr::Convert(_, crate::Target::Day(_), _)) {
                return Ok(Some(moment));
            }
            return self
                .convert(moment, crate::Target::Day(None), self.from(start))
                .map(Some);
        }
        let saved = self.at;
        let limit = if saved == 0 { 5 } else { 1 };
        let possible = self
            .words
            .iter()
            .skip(saved)
            .take(limit)
            .any(|word| word.alt.has(|p| matches!(p, WeekdayToday | RelativeDay)));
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
            let question = self.has(|p| matches!(p, WeekdayToday));
            let offset = self.word().and_then(|w| {
                w.alt
                    .roles()
                    .find_map(|(r, n)| matches!(r, RelativeDay).then_some(n.unwrap_or_default()))
            });
            if day.is_none() && (question || offset.is_some()) {
                day = Some((self.span(), question, offset.unwrap_or_default()));
                self.step();
                // A full question for today can include a local hour.
                // Project the resulting moment into any destination
                // before selecting its civil date.
                if question
                    && place.is_none()
                    && !timed
                    && let Some(clock) = self.leading_clock(true)?
                {
                    let date = self.relative_day(self.day_at_end(start), 0, None)?;
                    let moment = self.combine_moment(date, clock)?;
                    return self
                        .convert(moment, crate::Target::Day(None), self.from(start))
                        .map(Some);
                }
            } else if self.has(|r| matches!(r, CurrentMoment)) {
                timed = true;
                self.step();
            } else if place.is_none() {
                if self.has(|r| matches!(r, Production::Target)) {
                    self.step();
                }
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
        let Some((asked, question, offset)) = day else {
            return Ok(None);
        };
        let initial = saved == 0
            || saved
                .checked_sub(1)
                .and_then(|n| self.words.get(n))
                .is_some_and(|w| {
                    w.token.text == "(" || w.alt.has(|r| matches!(r, WeekdayQuestion))
                });
        let span = self.from(start);
        if !question {
            if !initial || self.word().is_some() && !self.is(")") {
                return Ok(None);
            }
            if timed {
                if offset != 0 {
                    return Ok(None);
                }
                let now = self.reference(asked, false)?;
                return if let Some(zone) = place {
                    self.convert(now, crate::Target::Zone(zone), span).map(Some)
                } else {
                    Ok(Some(now))
                };
            }
            if place.is_none() {
                return Ok(None);
            }
        }
        let value = self.relative_day(asked, offset, place.as_ref())?;
        self.convert(value, crate::Target::Day(place), span)
            .map(Some)
    }

    // Inside a complete weekday question a final relative day supplies
    // the date of a following clock. Keep the question outside the date.
    fn day_at_end(&self, asked: Span) -> Span {
        if let Some(name) = asked.text(&self.query.text) {
            for (i, _) in name.match_indices(' ') {
                if let Some(tail) = name.get(i.saturating_add(1)..)
                    && self.parser.words.get(&folded_key(tail)).is_some_and(|ws| {
                        ws.iter().any(|w| {
                            matches!(w.sense, crate::lexicon::Sense::Role(RelativeDay, Some(0)))
                        })
                    })
                {
                    return Span {
                        start: asked.end.saturating_sub(tail.encode_utf16().count()),
                        ..asked
                    };
                }
            }
        }
        asked
    }

    fn relative_day(&self, asked: Span, offset: i32, place: Option<&NamedZone>) -> Result<Value> {
        let invalid = || error(Reason::InvalidNumber, asked);
        let delta = jiff::Span::new().try_days(offset).map_err(|_| invalid())?;
        let here = self.home();
        if let Some(place) = place {
            // Add calendar days in the destination zone, keeping the
            // instant on the printed side of the conversion in local time.
            let zone = self.query.zones.resolve(&place.id).ok_or_else(invalid)?;
            let home = self.query.zones.resolve(&here.id).ok_or_else(invalid)?;
            let now =
                jiff::Timestamp::from_second(self.query.now.as_second()).map_err(|_| invalid())?;
            let then = now
                .to_zoned_datetime(zone)
                .checked_add(delta)
                .map_err(|_| invalid())?
                .with_time_zone(home);
            Ok(Value::new(
                Expr::Moment(then.datetime(), here),
                asked,
                Shape::of(Kind::Moment),
            ))
        } else {
            let date = self
                .now_at(&here)?
                .date()
                .checked_add(delta)
                .map_err(|_| invalid())?;
            Ok(Value::new(Expr::Date(date), asked, Shape::of(Kind::Date)))
        }
    }

    fn zone_difference(&mut self) -> Result<Value> {
        let start = self.span();
        self.step();
        if self.has(|p| matches!(p, ZoneOpening)) {
            self.step();
        }
        let first = self
            .zone(false)?
            .ok_or_else(|| error(Reason::Syntax, start))?;
        if self.has(|p| matches!(p, ZoneConnector)) {
            self.step();
        }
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
