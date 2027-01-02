//! Tests at the point where an evaluated amount or moment becomes rows for display.
#![allow(
    clippy::unwrap_used,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects
)]
use super::*;
use crate::render::{Render, printed_factors};
use unitcast_converter::Preferences;
use unitcast_evaluator::{Amount, Evaluation, Evaluator, Source};
use unitcast_number::{Scalar, decimal, integer};
use unitcast_parser::{Expr, Node, Target, Tree, UnitPlace};

fn fixture() -> (Engine, Request) {
    let reader = Engine::new(vec!["en".into()], "en").unwrap();
    let mut req = Request::new(
        locale_of("en").unwrap(),
        "2026-12-30T05:36:00Z".parse().unwrap(),
        "America/Los_Angeles",
        Rates::parse(include_str!("../../../data/corpus/rates-usd.json")).unwrap(),
    );
    req.count = 9;
    (reader, req)
}

#[test]
fn long_digits_are_requested_only_for_the_open_copy_menu() {
    let (engine, request) = fixture();
    for query in ["e^2.5 m", "ln(5) h"] {
        let reply = engine.answer(query, &request);
        assert!(reply.answers.len() > 1);
        assert!(reply.answers.iter().all(|a| !a.precision_ready()));
        let selected = reply.answers[1].clone();
        assert!(selected.has_copy_ways());
        assert!(reply.record(query, &request, Some(1)).is_some());
        assert!(!selected.precision_ready());
        let digits = selected.precise();
        assert_eq!(digits.last().unwrap().digits, 100);
        assert!(reply.answers[1].precision_ready());
        assert_eq!(reply.answers[1].precise(), digits);
        assert_eq!(
            reply.answers.iter().filter(|a| a.precision_ready()).count(),
            1
        );
    }
}

#[test]
fn tags_aliases_and_fallback() {
    assert_eq!(language_codes().next(), Some("en"));
    for code in language_codes() {
        assert_eq!(language_code(code), Some(code));
    }
    for (tag, expected) in [
        ("en-GB", "en"),
        ("in-ID", "id"),
        ("yue-Hant-HK", "zh"),
        ("EN", "en"),
    ] {
        assert_eq!(language_code(tag), Some(expected));
    }
    assert_eq!(language_code("tlh"), None);
    for codes in [vec![], vec!["tlh".into(), "en".into()]] {
        let engine = Engine::new(codes, "tlh").unwrap();
        assert_eq!(engine.typed().code, "en");
        assert!(std::ptr::eq(engine.typed(), &*engine.shown));
        assert_eq!(engine.shown.code, "en");
    }
    let engine = Engine::new(vec!["de".into()], "es").unwrap();
    assert_eq!(engine.typed().code, "de");
    assert_eq!(engine.shown.code, "es");
    for [a, b] in [["de", "es"], ["ar", "ko"], ["ja", "en"]] {
        for [first, second] in [[a, b], [b, a]] {
            let active = vec![first.into(), second.into()];
            let engine = Engine::new(active, second).unwrap();
            assert_eq!(engine.typed().code, first);
            assert_eq!(engine.shown.code, second);
        }
    }
}

#[test]
fn symbols_and_inflected_words_in_products_and_quotients() {
    let (engine, _) = fixture();
    let text = |expr: &[_], n| engine.unit_text(&engine.shown, expr, UnitPlace::After(n), true);
    for (unit, shown) in [
        ("kilometer/hour", "km/h"),
        ("pound/foot^3", "lb/ft³"),
        ("kilogram*meter/second^2", "kg·m/s²"),
        ("USD/foot^2/month", "USD/ft²/mo"),
        ("mile/hour", "mph"),
        ("pound-force/inch^2", "psi"),
        ("day", "days"),
        ("person/kilometer^2", "people/km²"),
        ("cup/day", "cups/day"),
    ] {
        assert_eq!(text(&engine.catalog.expression(unit).unwrap(), None), shown);
    }
    let one = integer(1);
    assert_eq!(text(&[("day".into(), 1)], Some(&one)), "day");
    assert_eq!(text(&[("meter".into(), -2)], None), "m⁻²");
}

#[test]
fn requested_quantities_and_split_units_are_single_answers() {
    let (engine, req) = fixture();
    let prefs = Preferences {
        uses: vec![
            ("yard".into(), 10.),
            ("centimeter".into(), 9.),
            ("gram".into(), 8.),
            ("light-year".into(), 7.),
        ],
        ..Default::default()
    };
    let catalog = &engine.catalog;
    let eval = Evaluator::new(
        catalog,
        &req.rates.values,
        engine.parser.data.zones.name_of(&req.zone),
        req.zones.as_ref(),
    );
    for (query, expected) in [
        ("0.001 kilometer", "0.001 km"),
        ("1000 JPY", "1,000.00 JPY"),
        ("5 meter", "5 m"),
        ("90 minute", "90 min"),
        ("158406 inch", "2 mi 2,640 ft 6 in"),
    ] {
        let (count, key) = query.split_once(' ').unwrap();
        let unit = catalog.expression(key).unwrap();
        let number = decimal(count).unwrap();
        let mut tree = Tree::from(Node::number(number.clone(), Span::default()));
        let source = printed_factors(&unit);
        let split = key == "inch";
        let target = if split {
            Target::Units(
                ["inch", "mile", "foot"]
                    .map(|id| printed_factors(&[(id.to_string(), 1)]))
                    .into(),
            )
        } else {
            Target::Unit(source.clone())
        };
        tree.target = Some(target);
        let render = Render::new(&engine, &req, &tree, &[]);
        let amount = Amount {
            value: (number * eval.conversion.factor_of(&unit).unwrap()).into(),
            dimension: catalog.dimension(&unit).unwrap(),
            source: Some(Source::Units(source)),
            is_written: true,
            parts: vec![],
        };
        let answers = render
            .forms(&Evaluation::Amount(amount), query, &eval, &prefs)
            .unwrap();
        assert_eq!(answers.len(), 1);
        assert_eq!(
            answers[0].kind,
            if split {
                Kind::Combined
            } else {
                Kind::Quantity
            }
        );
        assert_eq!(answers[0].text, expected, "{query}");
    }
}

#[test]
fn single_numbers_infinity_and_polar_forms() {
    let (engine, req) = fixture();
    let catalog = &engine.catalog;
    let eval = Evaluator::new(
        catalog,
        &req.rates.values,
        engine.parser.data.zones.name_of(&req.zone),
        req.zones.as_ref(),
    );
    let answers =
        |value: Scalar, source: Option<Source>, target: Option<Target>, favorites: &[&str]| {
            let mut tree = Tree::from(Node::number(integer(1), Span::default()));
            tree.target = target;
            let render = Render::new(&engine, &req, &tree, &[]);
            let dimension = match &source {
                Some(Source::Units(expr)) => catalog
                    .dimension(&unitcast_evaluator::factors(expr))
                    .unwrap(),
                _ => Default::default(),
            };
            let prefs = Preferences {
                uses: favorites
                    .iter()
                    .zip((1..=10).rev())
                    .map(|(id, score)| (id.to_string(), f64::from(score)))
                    .collect(),
                ..Default::default()
            };
            let a = Amount {
                value,
                dimension,
                source,
                is_written: false,
                parts: vec![],
            };
            render
                .forms(&Evaluation::Amount(a), "", &eval, &prefs)
                .unwrap()
        };
    for (source, target, kind, text) in [
        (None, None, Kind::Number, "0.25"),
        (None, Some(Target::Percent), Kind::Percent, "25%"),
        (Some(Source::Percent), None, Kind::Percent, "25%"),
        (None, Some(Target::NumberBase(16)), Kind::Digits, "0.4"),
    ] {
        let rows = answers(decimal("0.25").unwrap().into(), source, target, &[]);
        assert_eq!(rows.len(), 1);
        assert_eq!((rows[0].kind, rows[0].text.as_str()), (kind, text));
    }
    let unit = |key: &str| printed_factors(&catalog.expression(key).unwrap());
    for (key, expected) in [
        ("kilometer/hour", "kilometer/hour"),
        ("gigabyte*second/megabit", "second"),
    ] {
        let rows = answers(
            Scalar::infinity(false),
            Some(Source::Units(unit(key))),
            None,
            &[],
        );
        assert_eq!(rows.len(), 1);
        assert_eq!(rows[0].number, "∞");
        assert_eq!(rows[0].key.as_deref(), Some(expected));
    }
    let rows = answers(
        Scalar::infinity(false),
        Some(Source::Units(unit("fahrenheit"))),
        Some(Target::Unit(unit("fahrenheit"))),
        &[],
    );
    assert_eq!(rows.len(), 1);
    assert_eq!(rows[0].text, "∞ °F");
    for (units, polar) in [
        (&[][..], "2 ∠ −90°"),
        (&["meter"][..], "2 ∠ −90°"),
        (&["radian", "degree"][..], "2 ∠ −1.57 rad"),
    ] {
        let rows = answers(Scalar::complex(integer(0), integer(-2)), None, None, units);
        assert_eq!(rows.len(), 2);
        assert_eq!(rows[0].text, "−2i");
        assert_eq!(rows[1].text, polar);
    }
}

const TOKYO: &str = "Asia/Tokyo";
const LONDON: &str = "Europe/London";
const PACIFIC: &str = "America/Los_Angeles";

enum Written {
    Unix,
    Place,
    Date,
}

fn clock_answers(
    engine: &Engine,
    req: &Request,
    time: &str,
    id: &str,
    written: Option<Written>,
    target: Option<Written>,
) -> Vec<String> {
    let zone = engine.parser.data.zones.name_of(id);
    let tree = Node::number(integer(1), Span::default());
    let eval = Evaluator::new(
        &engine.catalog,
        &req.rates.values,
        engine.parser.data.zones.name_of(&req.zone),
        req.zones.as_ref(),
    );
    let rows = if let Ok(date) = time.parse::<jiff::civil::Date>()
        && !time.contains('T')
    {
        let node = if written.is_some() {
            Node::new(Expr::Date(date), Span::default())
        } else {
            tree
        };
        Render::new(engine, req, &node.into(), &[])
            .dates(date, &eval)
            .unwrap()
    } else {
        let local = time.parse::<jiff::civil::DateTime>().unwrap();
        let at = local
            .to_zoned_datetime(req.zones.resolve(id).unwrap())
            .unwrap();
        let is_unix = matches!(target, Some(Written::Unix));
        let kind = match (written, target) {
            (_, Some(Written::Place | Written::Date)) => Expr::AtZone(Box::new(tree), zone.clone()),
            (Some(Written::Unix), _) => Expr::Timestamp(Box::new(tree)),
            (Some(_), _) => Expr::Moment(local, zone.clone()),
            _ => tree.kind,
        };
        let mut tree = Tree::from(Node::new(kind, Span::default()));
        tree.target = is_unix.then_some(Target::Timestamp);
        Render::new(engine, req, &tree, &[])
            .moments(&unitcast_evaluator::PointInTime { at, zone }, &eval)
            .unwrap()
    };
    rows.into_iter()
        .map(|row| match row.kind {
            Kind::Date | Kind::LocalTime => {
                let iso = &row
                    .copies
                    .iter()
                    .find(|copy| copy.way == Way::Iso)
                    .unwrap()
                    .text;
                if iso.len() > 10 {
                    let name = row.text.split_whitespace().last().unwrap();
                    format!("{iso} {name}")
                } else {
                    iso.to_owned()
                }
            }
            Kind::Unix => format!("unix {}", row.text),
            _ => {
                assert_eq!(row.kind, Kind::FromNow);
                row.text
            }
        })
        .collect()
}

#[test]
fn zones_timestamps_and_distances() {
    let (engine, mut req) = fixture();
    let local = "2026-12-30T00:36";
    let noon = "2026-12-30T12:00";
    let answers =
        |time, id, written, target| clock_answers(&engine, &req, time, id, written, target);
    let pacific = "2026-12-30T00:36:00-08:00 Pacific";
    let utc = "2026-12-30T08:36:00Z UTC";
    let stamp = "unix 1798619760";
    assert_eq!(
        answers(local, PACIFIC, None, None),
        [pacific, utc, "in 3 h", stamp]
    );
    assert_eq!(answers(local, PACIFIC, None, Some(Written::Unix)), [stamp]);
    assert_eq!(
        answers(local, PACIFIC, Some(Written::Unix), None),
        [pacific, utc, "in 3 h"]
    );
    assert_eq!(
        answers(local, PACIFIC, Some(Written::Place), None)[0],
        pacific
    );
    let here = "2026-12-29T19:00:00-08:00 Pacific";
    let tokyo = "2026-12-30T12:00:00+09:00 Tokyo";
    let universal = "2026-12-30T03:00:00Z UTC";
    assert_eq!(
        answers(noon, TOKYO, None, None),
        [here, tokyo, universal, "2.6 h ago", "unix 1798599600"]
    );
    assert_eq!(answers(noon, TOKYO, None, Some(Written::Place)), [tokyo]);
    assert_eq!(
        answers(noon, TOKYO, Some(Written::Place), None),
        [here, universal, "2.6 h ago", "unix 1798599600"]
    );
    assert_eq!(
        answers("2026-12-29T21:36", PACIFIC, None, None),
        [
            "2026-12-29T21:36:00-08:00 Pacific",
            "2026-12-30T05:36:00Z UTC",
            "unix 1798608960"
        ]
    );
    req.zone = LONDON.to_owned();
    assert_eq!(
        clock_answers(&engine, &req, noon, LONDON, None, None),
        ["2026-12-30T12:00:00Z London", "in 6.4 h", "unix 1798632000"]
    );
    assert_eq!(
        clock_answers(&engine, &req, "2027-07-01T12:00", LONDON, None, None)[..2],
        [
            "2027-07-01T12:00:00+01:00 London",
            "2027-07-01T11:00:00Z UTC"
        ]
    );
}

#[test]
fn calendar_days_and_bare_dates() {
    let (engine, req) = fixture();
    let day = |date, written: bool| {
        clock_answers(
            &engine,
            &req,
            date,
            PACIFIC,
            written.then_some(Written::Date),
            None,
        )
    };
    let jan = "2027-01-08";
    let today = "2026-12-29";
    assert_eq!(day(jan, false), [jan, "in 10 days"]);
    assert_eq!(day("2026-12-27", false)[1], "2 days ago");
    assert_eq!(day(today, false), [today]);
    assert_eq!(day(jan, true), [jan, "in 10 days"]);
    assert_eq!(day(today, true)[..2], [today, "today"]);
    let past = day("2024-12-28", true);
    assert_eq!(past[1], "731 days ago");
    assert!(past[2].ends_with(" yr ago"));
}
