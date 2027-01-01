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
    fn local_time(&self, at: &ZonedDateTime, name: &NamedZone, day: bool, named: bool) -> Answer {
        let kind = if day {
            Expr::Date(at.date())
        } else {
            Expr::Moment(at.datetime(), name.clone())
        };
        let printed = self.engine.parser.print(
            &Node::new(kind, Span::default()),
            &self.request.locale,
            &self.engine.shown,
        );
        let text = if named {
            self.engine
                .shown
                .name_weekday(&printed.text, at.date().weekday() as i32)
        } else {
            printed.text
        };
        let text = if day && name.source.is_some() {
            format!("{text} {}", name.name)
        } else {
            text
        };
        let mut answer = Answer::new(Kind::LocalTime, text);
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
                let named = matches!(target, Target::Day(_));
                self.local_time(at, point.zone, point.day || named, named)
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
        let bare = point.day && point.written.is_some();
        let mut rows = Vec::new();
        if bare {
            rows.push(self.distance(&days, &catalog.day));
        }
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
            if !bare
                && offsets.len() > 1
                && matches!(point.written, Some(Target::Zone(_)))
                && time.offset() == at.offset()
            {
                continue;
            }
            rows.push(self.local_time(
                &time,
                zone,
                point.day && time.datetime() == at.datetime(),
                false,
            ));
        }
        let seconds = if point.day {
            days.mul(catalog.unit(&catalog.day)?.scale.factor.clone())
        } else {
            integer(stamp.as_second().checked_sub(now.as_second())?)
        };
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
        if !matches!(point.written, Some(Target::Timestamp)) {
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
        let a = render.local_time(&at, &zone, false, false);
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
