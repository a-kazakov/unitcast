use crate::{Answer, Kind, Span, Way, render::Render};
use jiff::{Timestamp, ZonedDateTime, tz::TimeZone};
use unitcast_catalog::{Unit, universal_zone};
use unitcast_evaluator::Evaluator;
use unitcast_number::{Fraction, One, Precision, Signed, Zero, integer};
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
                &*self.engine.shown,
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
    /// The time of the query where the user is, without parts of a second.
    fn now(&self) -> Option<ZonedDateTime> {
        let home = self.request.zones.resolve(&self.request.zone)?;
        let now = Timestamp::from_second(self.request.now.as_second()).ok()?;
        Some(now.to_zoned_datetime(home))
    }
    pub fn dates(&self, date: Date, eval: &Evaluator<'_>) -> Option<Vec<Answer>> {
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
            let now = self.now()?;
            let same_time = date.to_datetime(now.time());
            let then = same_time.to_zoned_datetime(now.time_zone().clone()).ok()?;
            self.distances(&mut rows, &then, true, eval)?;
        }
        Some(rows)
    }

    fn distance(&self, number: &Fraction, unit: &str) -> Option<Answer> {
        let words = self.engine.shown.clone();
        let ahead = number.is_positive();
        let (size, name) = (number.abs(), unit.to_owned());
        let mut answer = if size.is_zero() {
            let mut today = Answer::new(Kind::FromNow, words.today().to_owned());
            today.formatted();
            today
        } else {
            let layout = move |n: &[(&str, &Fraction)]| {
                let Some((text, size)) = n.first() else {
                    return String::new();
                };
                let place = UnitPlace::After(Some(size));
                if ahead {
                    words.ahead(&name, text, place)
                } else {
                    words.passed(&name, text, place)
                }
            };
            let n = self.numbers.write(&size, Precision::Quantity, None).text;
            let kind = (Kind::FromNow, Way::WithUnits);
            let mut answer = self.composed(
                kind.0,
                kind.1,
                vec![size.into()],
                Precision::Quantity,
                layout,
            )?;
            answer.formatted();
            let before = answer.text.split_once(&n).map_or("", |(text, _)| text);
            let start = before.encode_utf16().count();
            answer.rounded_at = answer.rounded_at.map(|_| start);
            answer
        };
        self.lengths(&mut answer, &[vec![(unit.to_owned(), 1)]]);
        Some(answer)
    }

    /// Whether `row` means the same as the query, whatever the day is. A date that is today does
    /// not say so.
    pub fn repeats(&self, row: &str, query: &str) -> bool {
        let mut q = self.engine.settings(row, self.request).0;
        let day = jiff::SignedDuration::from_hours(24);
        q.now = q.now.checked_add(day).unwrap_or(q.now);
        let parser = &self.engine.parser;
        let row = parser.parse(&q);
        query.clone_into(&mut q.text);
        let query = parser.parse(&q);
        matches!((row, query), (Ok(a), Ok(b)) if a.tree.same_meaning(&b.tree))
    }

    pub fn moments(&self, point: &PointInTime, eval: &Evaluator<'_>) -> Option<Vec<Answer>> {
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
        self.distances(&mut rows, at, false, eval)?;
        if !matches!(&self.tree.kind, Expr::Timestamp(n) if matches!(n.kind, Expr::Number(..))) {
            rows.push(unix);
        }
        Some(rows)
    }

    /// Counted as the text of the answer is read: from this minute, along the calendar.
    fn distances(
        &self,
        rows: &mut Vec<Answer>,
        to: &ZonedDateTime,
        is_day: bool,
        eval: &Evaluator<'_>,
    ) -> Option<()> {
        let catalog = &self.engine.catalog;
        let from = self.now()?;
        let to = &to.with_time_zone(from.time_zone().clone());
        let clock = catalog.expression(&catalog.clock)?;
        let hour = &catalog.unit(&catalog.clock)?.scale.factor;
        let fills = |n: &Fraction| n.abs() >= Fraction::one();
        // A whole number of a longer unit than an hour is read as a date.
        let keeps_time = |n: &Fraction, unit: &Unit| {
            let shown = self.numbers.write(n, Precision::Quantity, None).value;
            is_day || &unit.scale.factor <= hour || !shown.is_integer()
        };
        // A distance has the largest unit of time that it fills, and days if it fills one.
        let largest = self
            .engine
            .families
            .related(catalog, &clock)
            .filter_map(|f| catalog.unit(&f.key))
            .filter(|u| {
                let words = self.engine.shown.ahead(&u.id, "1", UnitPlace::After(None));
                u.scale.factor >= Fraction::one() && !words.is_empty()
            })
            .filter_map(|u| Some((eval.distance(&from, to, &u.id)?, u)))
            .find(|(n, u)| fills(n) && keeps_time(n, u));
        let day = catalog.unit(&catalog.day)?;
        let days = eval
            .distance(&from, to, &day.id)
            .filter(|n| is_day || fills(n) && keeps_time(n, day));
        let days = days.map(|n| (n, day));
        let mut found = days.into_iter().chain(largest).collect::<Vec<_>>();
        found.dedup_by_key(|(_, unit)| &unit.id);
        for (count, unit) in found {
            rows.push(self.distance(&count, &unit.id)?);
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
