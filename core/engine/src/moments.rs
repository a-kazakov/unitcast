use crate::{Answer, Kind, Span, Way, render::Render};
use jiff::{Timestamp, ZonedDateTime, tz::TimeZone};
use std::ops::Mul;
use unitcast_catalog::universal_zone;
use unitcast_number::{CheckedDiv, Fraction, One, Precision, Signed, Zero, integer};
use unitcast_parser::{Expr, NamedZone, Node, Target, UnitPlace};

pub(crate) struct Moment<'a> {
    pub at: &'a ZonedDateTime,
    pub zone: &'a NamedZone,
    pub day: bool,
    pub target: Option<&'a Target>,
    pub written: Option<&'a Target>,
}

impl Render<'_> {
    fn local_time(&self, at: &ZonedDateTime, name: &NamedZone, day: bool) -> Answer {
        let kind = if day {
            Expr::Date(at.date())
        } else {
            Expr::Moment(at.datetime(), name.clone())
        };
        let printed = self.engine.parser.print(
            &Node::new(kind, Span::default()),
            &self.request.locale,
            &*self.engine.shown,
        );
        let text = if day {
            self.engine
                .shown
                .name_weekday(&printed.text, at.date().weekday() as i32)
        } else {
            printed.text.clone()
        };
        let mut answer = Answer::new(Kind::LocalTime, text);
        answer.copy(Way::Formatted, printed.text);
        answer.formatted();
        if day {
            answer.copy(Way::Iso, at.date().to_string());
        } else {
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
        }
        answer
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

    pub fn moments(&self, point: Moment<'_>) -> Option<Vec<Answer>> {
        let catalog = &self.engine.catalog;
        let at = point.at;
        let stamp = at.timestamp();
        let mut unix = Answer::new(
            Kind::Unix,
            self.numbers.ungrouped(&integer(stamp.as_second())),
        );
        unix.copy(Way::Number, unix.text.replace('−', "-"));
        if let Some(target) = point.target {
            return Some(vec![if matches!(target, Target::Timestamp) {
                unix
            } else {
                self.local_time(at, point.zone, point.day)
            }]);
        }
        let home = self.request.zones.resolve(&self.request.zone)?;
        let here = self.engine.parser.data.zones.name_of(&self.request.zone);
        let universal = self.engine.parser.data.zones.name_of(universal_zone());
        let now = Timestamp::from_second(self.request.now.as_second()).ok()?;
        let days = integer(i64::from(
            now.to_zoned_datetime(home.clone())
                .date()
                .until(at.date())
                .ok()?
                .get_days(),
        ));
        let mut rows = Vec::new();
        if point.day {
            // A date is not an instant: it has no other zones and no Unix time.
            rows.push(self.local_time(at, point.zone, true));
        } else {
            let mut offsets = Vec::new();
            for (time, zone) in [
                (at.with_time_zone(home), &here),
                (at.clone(), point.zone),
                (at.with_time_zone(TimeZone::UTC), &universal),
            ] {
                if offsets.contains(&time.offset()) {
                    continue;
                }
                offsets.push(time.offset());
                if offsets.len() > 1
                    && matches!(point.written, Some(Target::Zone(_)))
                    && time.offset() == at.offset()
                {
                    continue;
                }
                rows.push(self.local_time(&time, zone, false));
            }
        }
        let day = catalog.unit(&catalog.day)?;
        let seconds = if point.day {
            days.mul(day.scale.factor.clone())
        } else {
            integer(stamp.as_second().checked_sub(now.as_second())?)
        };
        // A distance has the first unit of time that it fills, and days if it fills one.
        let clock = catalog.expression(&catalog.clock)?;
        let first = self
            .engine
            .families
            .related(catalog, &clock)
            .filter_map(|f| catalog.unit(&f.key))
            .filter(|u| u.scale.factor >= Fraction::one())
            .find(|u| seconds.abs() >= u.scale.factor);
        let days = (point.day || seconds.abs() >= day.scale.factor).then_some(day);
        let mut units = days.into_iter().chain(first).collect::<Vec<_>>();
        units.dedup_by_key(|u| &u.id);
        for unit in units {
            rows.push(self.distance(&seconds.checked_div(&unit.scale.factor)?, &unit.id)?);
        }
        if !point.day && !matches!(point.written, Some(Target::Timestamp)) {
            rows.push(unix);
        }
        Some(rows)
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
        let a = render.local_time(&at, &zone, false);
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
