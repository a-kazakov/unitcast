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
            if matches!(moment.node.kind, Expr::Convert(_, crate::Target::Day, _)) {
                return Ok(Some(moment));
            }
            return self
                .convert(moment, crate::Target::Day, self.from(start))
                .map(Some);
        }
        let saved = self.at;
        let source = self.word().and_then(|w| w.alt.zone.as_ref()).is_some();
        if source && saved != 0 {
            return Ok(None);
        }
        let place = if source {
            self.step();
            let zone = self.words.get(saved).and_then(|w| w.alt.zone.clone());
            if self.has(|p| matches!(p, ReverseScale)) {
                self.step();
            }
            zone
        } else {
            None
        };
        let question = self.has(|r| matches!(r, WeekdayToday));
        let offset = self.word().and_then(|w| {
            w.alt
                .roles()
                .find_map(|(r, n)| matches!(r, RelativeDay).then_some(n.unwrap_or_default()))
        });
        if !question && offset.is_none() {
            self.at = saved;
            return Ok(None);
        }
        self.step();
        if self.has(|r| matches!(r, CurrentMoment)) {
            self.step();
        }
        let zone = if let Some(zone) = place {
            Some(zone)
        } else {
            if self.has(|r| matches!(r, Production::Target)) {
                self.step();
            }
            self.zone(false).map_err(|mut e| {
                e.span = start.union(e.span);
                e
            })?
        };
        if self.has(|r| matches!(r, CurrentMoment)) {
            self.step();
        }
        if !question && (zone.is_none() || (self.word().is_some() && !self.is(")"))) {
            self.at = saved;
            return Ok(None);
        }
        let span = self.from(start);
        let zone = zone.unwrap_or_else(|| self.home());
        let delta = jiff::Span::new()
            .try_days(offset.unwrap_or_default())
            .map_err(|_| error(Reason::InvalidNumber, span))?;
        let date = self
            .now_at(&zone)?
            .date()
            .checked_add(delta)
            .map_err(|_| error(Reason::InvalidNumber, span))?;
        let value = Value::new(Expr::Date(date), span, Shape::of(Kind::Date));
        self.convert(value, crate::Target::Day, span).map(Some)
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
                .to_zoned(tz)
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
