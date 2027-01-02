use crate::{Answer, Kind, Span, Way, render::Render};
use jiff::{ZonedDateTime, tz::TimeZone};
use std::ops::Mul;
use unitcast_catalog::universal_zone;
use unitcast_number::{CheckedDiv, Fraction, One, Precision, Signed, Zero, integer};
use unitcast_parser::{Expr, NamedZone, Node, Target, UnitPlace};

use jiff::civil::{Date, Time};
use unitcast_evaluator::PointInTime;

impl Render<'_> {
    fn printed(&self, kind: Expr) -> String {
        self.engine
            .parser
            .print(
                &Node::new(kind, Span::default()),
                &self.request.locale,
                &self.engine.shown,
            )
            .text
    }
    pub fn clock(&self, time: Time) -> Answer {
        let mut answer = Answer::new(Kind::Time, self.printed(Expr::Time(time)));
        answer.formatted();
        answer.copy(Way::Iso, time.to_string());
        answer
    }
    fn local_time(&self, at: &ZonedDateTime, name: &NamedZone) -> Answer {
        let mut answer = Answer::new(
            Kind::LocalTime,
            self.printed(Expr::Moment(at.datetime(), name.clone())),
        );
        answer.formatted();
        let stamp = at.timestamp();
        let offset = at.offset().seconds();
        if offset % 60 == 0 {
            let suffix = if offset == 0 {
                "Z".to_owned()
            } else {
                at.strftime("%:z").to_string()
            };
            answer.copy(Way::Iso, format!("{}{suffix}", at.datetime()));
        }
        answer.copy(Way::IsoUtc, stamp.to_string());
        answer.copy(Way::Unix, stamp.as_second().to_string());
        answer
    }
    pub fn dates(&self, date: Date) -> Option<Vec<Answer>> {
        let printed = self.printed(Expr::Date(date));
        let text = self
            .engine
            .shown
            .name_weekday(&printed, date.weekday() as i32);
        let mut answer = Answer::new(Kind::Date, text);
        answer.copy(Way::Formatted, printed);
        answer.formatted();
        answer.copy(Way::Iso, date.to_string());
        let mut rows = vec![answer];
        if !matches!(self.tree.kind, Expr::Convert(..)) {
            let catalog = &self.engine.catalog;
            let home = self.request.zones.resolve(&self.request.zone)?;
            let today = self.request.now.to_zoned_datetime(home).date();
            let days = integer(i64::from(today.until(date).ok()?.get_days()));
            let bare = matches!(self.tree.kind, Expr::Date(_));
            if bare {
                rows.push(self.distance(&days, &catalog.day));
            }
            let seconds = days.mul(catalog.unit(&catalog.day)?.scale.factor.clone());
            self.distances(&mut rows, seconds, bare)?;
        }
        Some(rows)
    }

    fn distance(&self, number: &Fraction, unit: &str) -> Answer {
        let n = self.numbers.write(&number.abs(), Precision::Quantity, None);
        let place = UnitPlace::After(Some(&n.value));
        let words = &self.engine.shown;
        let text = if number.is_zero() {
            words.today().to_owned()
        } else if number.is_positive() {
            words.ahead(unit, &n.text, place)
        } else {
            words.passed(unit, &n.text, place)
        };
        let start = text
            .split_once(&n.text)
            .map_or(0, |(before, _)| before.encode_utf16().count());
        let mut answer = Answer::new(Kind::FromNow, text);
        answer.rounded_at = (number.abs() != n.value).then_some(start);
        self.lengths(&mut answer, &[vec![(unit.to_owned(), 1)]]);
        answer.formatted();
        answer
    }

    pub fn moments(&self, point: &PointInTime) -> Option<Vec<Answer>> {
        let at = &point.at;
        let stamp = at.timestamp();
        let mut unix = Answer::new(
            Kind::Unix,
            self.numbers.ungrouped(&integer(stamp.as_second())),
        );
        unix.copy(Way::Number, unix.text.replace('−', "-"));
        if matches!(self.tree.kind, Expr::Convert(_, Target::Timestamp, _)) {
            return Some(vec![unix]);
        }
        if self.tree.destination().is_some() {
            return Some(vec![self.local_time(at, &point.zone)]);
        }
        let home = self.request.zones.resolve(&self.request.zone)?;
        let here = self.engine.parser.data.zones.name_of(&self.request.zone);
        let universal = self.engine.parser.data.zones.name_of(universal_zone());
        let mut offsets = Vec::new();
        let mut rows = Vec::new();
        let written = matches!(self.tree.kind, Expr::Moment(t, _) if t == at.datetime());
        for (time, zone) in [
            (at.with_time_zone(home), &here),
            (at.clone(), &point.zone),
            (at.with_time_zone(TimeZone::UTC), &universal),
        ] {
            if offsets.contains(&time.offset()) {
                continue;
            }
            offsets.push(time.offset());
            if offsets.len() > 1 && written && time.offset() == at.offset() {
                continue;
            }
            rows.push(self.local_time(&time, zone));
        }
        let seconds = integer(
            stamp
                .as_second()
                .checked_sub(self.request.now.as_second())?,
        );
        self.distances(&mut rows, seconds, false)?;
        if !matches!(&self.tree.kind, Expr::Timestamp(n) if matches!(n.kind, Expr::Number(..))) {
            rows.push(unix);
        }
        Some(rows)
    }

    fn distances(&self, rows: &mut Vec<Answer>, seconds: Fraction, bare: bool) -> Option<()> {
        let catalog = &self.engine.catalog;
        if !seconds.is_zero() {
            let clock = catalog.expression(&catalog.clock)?;
            let form = self
                .engine
                .families
                .related(catalog, &clock)
                .filter(|f| f.units.len() == 1 && f.units.first().is_some_and(|u| u.len() == 1))
                .filter_map(|f| catalog.unit(&f.key))
                .filter(|u| u.scale.factor >= Fraction::one());
            let mut units = form.peekable();
            let first = *units.peek()?;
            let unit = units
                .find(|u| seconds.abs() >= u.scale.factor)
                .unwrap_or(first);
            if !bare || unit.id != catalog.day {
                rows.push(self.distance(&seconds.checked_div(&unit.scale.factor)?, &unit.id));
            }
        }
        Some(())
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::{Engine, Rates, Request, locale_of};
    use unitcast_catalog::BundledZones;
    use unitcast_parser::ZoneResolver;

    #[test]
    fn iso_copies_have_seconds_and_preserve_the_offset() {
        let e = Engine::new(vec!["en".into()], "en").unwrap();
        let instant = "2026-12-30T19:50:00Z".parse().unwrap();
        let r = Request::new(
            locale_of("en").unwrap(),
            instant,
            "America/Los_Angeles",
            Rates::parse(include_str!("../../data/corpus/rates-usd.json")).unwrap(),
        );
        let tree = Node::number(integer(1), Span::default());
        let render = Render::new(&e, &r, &tree, &[]);
        let zone = e.parser.data.zones.name_of("Asia/Tokyo");
        let at = r
            .now
            .to_zoned_datetime(BundledZones.resolve(&zone.id).unwrap());
        let a = render.local_time(&at, &zone);
        assert_eq!(
            a.copies
                .iter()
                .skip(1)
                .map(|c| c.text.as_str())
                .collect::<Vec<_>>(),
            [
                "2026-12-31T04:50:00+09:00",
                "2026-12-30T19:50:00Z",
                "1798660200"
            ]
        );
    }
}
