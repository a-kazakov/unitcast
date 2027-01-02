#![forbid(unsafe_code)]
#![allow(
    clippy::unwrap_used,
    clippy::panic,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects
)]

mod support;
use jiff::{Timestamp, civil::DateTime, tz::Offset};
use std::collections::{BTreeMap, BTreeSet};
use support::{engine, request_without_buttons as request, with_lengths};
use unitcast::{Answer, Kind, Request};
use unitcast_catalog::{Catalog, Language};
use unitcast_converter::Measured;
use unitcast_evaluator::{Amount, Evaluation, Evaluator, Reason, factors};
use unitcast_number::{Scalar, decimal, integer};
use unitcast_parser::{Dimension, Parser, Query, Target, Tree};

type Row = BTreeMap<String, String>;
fn rows() -> impl Iterator<Item = Row> {
    include_str!("../../data/corpus/corpus.jsonl")
        .lines()
        .filter(|s| !s.trim().is_empty())
        .map(|s| serde_json::from_str(s).unwrap())
}

struct World<'a> {
    parser: Parser,
    input: Query,
    words: Language,
    eval: Evaluator<'a>,
}

#[derive(Debug, PartialEq, Eq)]
enum Value {
    Unknown,
    Error(Reason),
    Quantity(Scalar, Dimension),
    Moment(Timestamp, Offset),
    Date(jiff::civil::Date),
    Time(jiff::civil::Time),
}

impl<'a> World<'a> {
    fn new(catalog: &'a Catalog, r: &'a Request) -> Self {
        let data = catalog.parser_data(&["en".into()], "en").unwrap();
        let here = data.zones.name_of(&r.zone);
        Self {
            eval: Evaluator::new(catalog, &r.rates.values, here, r.zones.as_ref()),
            parser: Parser::new(data, unitcast_rules::rules()).unwrap(),
            words: catalog.language("en").unwrap(),
            input: Query {
                cancelled: None,
                text: String::new(),
                now: r.now,
                zone: r.zone.clone(),
                zones: r.zones.clone(),
                locale: r.locale.clone(),
                choices: vec![],
                seen: vec![],
                preferred: Default::default(),
                local: Default::default(),
                languages: Default::default(),
            },
        }
    }

    fn parse(&self, text: &str) -> Option<Tree> {
        let q = Query {
            cancelled: None,
            text: text.to_owned(),
            ..self.input.clone()
        };
        self.parser.parse(&q).ok().map(|p| p.tree)
    }

    fn measured<'b>(&'b self, a: &'b Amount) -> Measured<'b> {
        Measured {
            conversion: &self.eval.conversion,
            value: &a.value,
            dimension: &a.dimension,
            unit: a.unit(),
        }
    }

    fn value(&self, tree: &Tree) -> Value {
        match (self.eval.evaluate(&tree.value), &tree.target) {
            (Err(e), _) => Value::Error(e.reason),
            (Ok(Evaluation::Date(d)), _) => Value::Date(d),
            (Ok(Evaluation::Time(t)), _) => Value::Time(t),
            (Ok(Evaluation::Amount(a)), None | Some(Target::Percent)) => {
                Value::Quantity(a.value, a.dimension)
            }
            (Ok(Evaluation::Amount(a)), Some(target)) => {
                let measured = self.measured(&a);
                match (measured.number_for(target), target.units()) {
                    (Err(e), _) => Value::Error(e.into()),
                    (Ok(number), []) => Value::Quantity(number, Dimension::default()),
                    (Ok(_), [unit, ..]) => {
                        let unit = factors(unit);
                        let dimension = self.eval.catalog.dimension(&unit).unwrap();
                        Value::Quantity(measured.value_for(&unit).unwrap(), dimension)
                    }
                }
            }
            (Ok(Evaluation::PointInTime(p)), Some(Target::Date)) => Value::Date(p.at.date()),
            (Ok(Evaluation::PointInTime(p)), Some(Target::Time)) => Value::Time(p.at.time()),
            (Ok(Evaluation::PointInTime(p)), _) => Value::Moment(p.at.timestamp(), p.at.offset()),
        }
    }

    fn read(&self, text: &str) -> Value {
        self.parse(text)
            .map_or(Value::Unknown, |tree| self.value(&tree))
    }

    fn expected(&self, row: &Row) -> Value {
        match row.get("error").map(String::as_str) {
            Some("too_large") => return Value::Error(Reason::TooLarge),
            Some("undefined") => return Value::Error(Reason::Undefined),
            Some("out_of_domain") => return Value::Error(Reason::OutOfDomain),
            Some(_) => return Value::Unknown,
            None => {}
        }
        let text = &row["value"];
        let unit = row.get("unit").map(String::as_str).unwrap_or_default();
        if matches!(
            unit,
            "" | "decimal" | "hexadecimal" | "binary" | "octal" | "base 7"
        ) {
            return match decimal(text) {
                Ok(n) => Value::Quantity(n.into(), Dimension::default()),
                Err(_) => self.read(text),
            };
        }
        // A few abbreviations denote a different unit when typed on their own.
        let name = match unit {
            "kt TNT" => "kilotons of TNT",
            "Kibps" => "kibibits/second",
            "C" => "coulombs",
            "C/kg" => "coulombs/kilogram",
            "rd" => "rads",
            "nt" => "nits",
            "dpt" => "diopters",
            other => other,
        };
        self.read(&format!("{text} {name}"))
    }
}

// Both components have a relative tolerance of 1e-9 against the magnitude.
// Squaring the comparison avoids rounding the magnitude's square root.
fn close(expected: &Scalar, actual: &Scalar) -> bool {
    match (expected.parts(), actual.parts()) {
        (Some((a, b)), Some((x, y))) => {
            let limit = a.pow(2) + b.pow(2);
            let scale = integer(1_000_000_000);
            ((x - a) * &scale).pow(2) <= limit && ((y - b) * scale).pow(2) <= limit
        }
        _ => expected == actual,
    }
}

fn agrees(world: &World<'_>, row: &Row, actual: &Value) -> bool {
    if let Value::Date(d) = actual {
        return row["unit"] == "date" && row["value"] == d.to_string();
    }
    if let Value::Time(t) = actual {
        return row["value"].parse::<jiff::civil::Time>().ok() == Some(*t);
    }
    if let Value::Moment(instant, offset) = actual {
        let text = &row["value"];
        if row["unit"] == "unix" {
            return *instant == Timestamp::from_second(text.parse().unwrap()).unwrap();
        }
        let Some(local) = text
            .strip_suffix('Z')
            .or_else(|| text.rsplit_once(['+', '-']).map(|(local, _)| local))
        else {
            return false;
        };
        return text.parse::<Timestamp>().ok() == Some(*instant)
            && local.parse::<DateTime>().ok() == Some(offset.to_datetime(*instant));
    }
    match (world.expected(row), actual) {
        (Value::Quantity(n, d), Value::Quantity(got, dimension)) => {
            d == *dimension && close(&n, got)
        }
        (expected, got) => row.contains_key("error") && expected == *got,
    }
}

#[test]
fn values_and_printed_lines_preserve_dimensions_instants_and_errors() {
    let catalog = Catalog::load().unwrap();
    let request = request("en");
    let world = World::new(&catalog, &request);
    let mut problems = vec![];
    let mut count = 0;
    let mut asked = 0;
    for row in rows() {
        count += 1;
        let id = &row["id"];
        let query = &row["query"];
        let tree = world.parse(query);
        let actual = tree.as_ref().map_or(Value::Unknown, |t| world.value(t));
        if id != "82-25" && !agrees(&world, &row, &actual) {
            problems.push(format!("{id} {query}: got {actual:?}"));
        }
        let Some(tree) = tree else { continue };
        let line = world.parser.print(
            &with_lengths(&world.eval, &tree),
            &request.locale,
            &world.words,
        );
        let again = world.read(&line.text);
        if again != actual {
            problems.push(format!(
                "{id} {query} -> {}: {actual:?} became {again:?}",
                line.text
            ));
        }
        if let Ok(Evaluation::Amount(a)) = world.eval.evaluate(&tree.value)
            && let Some(Target::Unit(target)) = &tree.target
            && let Ok(n) = world.measured(&a).number_in(&factors(target))
            && n.real().is_some()
            && id != "82-25"
        {
            asked += 1;
            let wanted = row.get("value").and_then(|s| decimal(s).ok());
            if !wanted.is_some_and(|wanted| close(&wanted.into(), &n)) {
                problems.push(format!("{id} {query}: wrong value in requested unit"));
            }
        }
    }
    assert_eq!(count, 3907);
    assert!(
        problems.is_empty(),
        "{} failed: {:#?}",
        problems.len(),
        problems.iter().take(15).collect::<Vec<_>>()
    );
    assert!(asked > 1100, "only {asked} requested units");
}

fn digits(a: &Answer) -> String {
    a.precise()
        .last()
        .unwrap_or_else(|| a.copies.first().unwrap())
        .text
        .clone()
}

#[test]
fn exact_forms_repeat_the_longest_copy_when_typed_again() {
    let engine = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 1;
    let queries = rows()
        .map(|row| row["query"].clone())
        .collect::<BTreeSet<_>>();
    let mut count = 0;
    for query in queries {
        let response = engine.answer(&query, &r);
        let Some(answer) = response.answers.first() else {
            continue;
        };
        let Some(exact) = &answer.exact else { continue };
        count += 1;
        let typed = engine.answer(&exact.number, &r);
        let other = typed
            .answers
            .first()
            .unwrap_or_else(|| panic!("{query} -> {}: {:?}", exact.number, typed.error));
        assert_eq!(exact.unit, answer.unit, "{query}");
        assert_eq!(digits(answer), digits(other), "{query} -> {}", exact.number);
    }
    assert!(count > 50, "only {count} exact forms");
}

fn marked(a: &Answer) -> String {
    let mut text = a.text.encode_utf16().collect::<Vec<_>>();
    if let Some(index) = a.rounded_at {
        text.insert(index, '≈' as u16);
    }
    String::from_utf16(&text).unwrap()
}

#[test]
fn rounding_marker_describes_the_whole_answer_but_is_never_copied() {
    let engine = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 8;
    std::sync::Arc::make_mut(&mut r.rates)
        .values
        .insert("EUR".into(), decimal("1.23456789").unwrap());
    let answers = |q: &str| engine.answer(q, &r).answers;
    for row in include_str!("fixtures/rounding.txt").lines() {
        let (q, expected) = row.split_once(" | ").unwrap();
        let rows = answers(q);
        let first = rows.first().unwrap_or_else(|| panic!("no answer to {q}"));
        assert_eq!(marked(first), expected, "{q}");
        assert!(
            first
                .copies
                .iter()
                .chain(&first.precise())
                .all(|c| !c.text.contains('≈')),
            "{q}"
        );
    }
    let only = |q: &str, kind| {
        let mut rows = answers(q).into_iter().filter(|a| a.kind == kind);
        let row = rows.next().unwrap();
        assert!(rows.next().is_none(), "{q}");
        row
    };
    assert_eq!(only("176 cm", Kind::Combined).rounded_at, Some(0));
    assert_eq!(answers("1 + 2i")[1].rounded_at, Some(0));
    assert_eq!(answers("3i")[1].rounded_at, None);
    assert_eq!(
        marked(&only("3:01 pm tomorrow", Kind::FromNow)),
        "in ≈17.42 h"
    );
}

#[test]
fn functions_count_angles_or_retain_their_units_as_requested() {
    let engine = engine(&["en"], "en");
    let request = request("en");
    let rounded = engine.answer("round(atan(1))", &request);
    assert_eq!(rounded.answers[0].text, "1 rad");
    assert_eq!(rounded.menus[0].options.len(), 6);
    let numeric = engine.answer("asin(0.5) rad * 180 / pi", &request);
    assert_eq!(numeric.answers[0].text, "30");
    let sum = engine.answer("round(atan(1) + 45 deg)", &request);
    assert_eq!(sum.answers[0].text, "90°");
    assert_eq!(
        sum.parsed.unwrap().text,
        "round(atan(1) degrees + 45 degrees)"
    );
}

#[test]
fn angle_counts_and_ratios_convert_like_numbers() {
    let engine = engine(&["en"], "en");
    let request = request("en");
    for (query, expected) in [
        ("1 m in %", "100,000,000%"),
        ("180 degrees in %", "314.1592654%"),
        ("asin(1) degrees in %", "157.0796327%"),
        ("sin(asin(1) degrees) in hex", "1"),
    ] {
        let answer = engine.answer(query, &request);
        assert_eq!(answer.answers[0].text, expected, "{query}");
        let line = answer.parsed.unwrap().text;
        assert_eq!(
            engine.answer(&line, &request).answers[0].text,
            expected,
            "{line}"
        );
    }
    assert!(engine.answer("1 meter in %", &request).error.is_some());
}

/// A target chooses the form of an answer and does not change the calculation.
#[test]
fn a_value_is_the_same_with_any_target() {
    let catalog = Catalog::load().unwrap();
    let request = request("en");
    let world = World::new(&catalog, &request);
    let Value::Quantity(_, angle) = world.value(&world.parse("1 rad").unwrap()) else {
        panic!("an angle has a dimension");
    };
    for (query, targets) in [
        ("20 km / 2 h", ["in mph", "mph", "in h/km"]),
        ("asin(0.5)", ["in deg", "in %", "in hex"]),
        ("3 pm tomorrow in Tokyo", ["to time", "to date", "in unix"]),
    ] {
        let alone = world.parse(query).unwrap();
        for target in targets {
            let tree = world.parse(&format!("{query} {target}")).unwrap();
            assert!(tree.target.is_some(), "{query} {target}");
            // A radian is a name for the number one.
            let quantity = |tree: &Tree| match world.value(tree) {
                Value::Quantity(n, d) if d == angle => Value::Quantity(n, Dimension::default()),
                value => value,
            };
            let value = quantity(&tree.value.into());
            assert_eq!(value, quantity(&alone), "{query} {target}");
        }
    }
}

#[test]
fn a_remainder_and_a_hypotenuse_require_multiplicative_scales() {
    let engine = engine(&["en"], "en");
    let mut request = request("en");
    let angle = "370 deg mod 360 deg in deg";
    for (query, expected) in [
        (angle, "10°"),
        ("370 K mod 360 K", "10 K"),
        ("hypot(3 K, 4 K)", "5 K"),
        ("avg(2 °C, 4 °C)", "3 °C"),
    ] {
        assert_eq!(
            engine.answer(query, &request).answers[0].text,
            expected,
            "{query}"
        );
    }
    for query in ["370 °C mod 360 K", "370 K mod 360 °C", "hypot(3 °C, 4 °C)"] {
        let response = engine.answer(query, &request);
        assert_eq!(
            response.error.unwrap().reason,
            unitcast::Reason::OutOfDomain,
            "{query}"
        );
    }
    for pick in ["4:7:1*celsius^1", "16:19:1*celsius^1"] {
        request.picks.push(unitcast::Pick::decode(pick).unwrap());
        let response = engine.answer(angle, &request);
        assert_eq!(
            response.error.unwrap().reason,
            unitcast::Reason::OutOfDomain,
            "{pick}"
        );
    }
}

#[test]
fn a_composite_divisor_keeps_its_stated_length_when_retyped() {
    let c = Catalog::load().unwrap();
    let r = request("en");
    let w = World::new(&c, &r);
    let print = |n: &Tree| w.parser.print(n, &r.locale, &w.words).text;
    for q in [
        "1 mSv per 1 year / uSv/h",
        "20 EUR / (365 days/mile)",
        "1 m / (30 days/km)",
    ] {
        let original = w.parse(q).unwrap();
        let stated = with_lengths(&w.eval, &original);
        let shown = print(&stated);
        let again = w.parse(&shown).unwrap_or_else(|| panic!("{shown}"));
        let repeated = with_lengths(&w.eval, &again);
        assert_eq!(w.value(&original), w.value(&again), "{q}: {shown}");
        assert!(
            stated.same_meaning(&repeated),
            "{q} -> {shown} -> {}\n{stated:?}\n{repeated:?}",
            print(&repeated)
        );
        assert_eq!(shown, print(&repeated), "{q}");
    }
}

#[test]
fn factorial_error_includes_the_parenthesized_argument() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for q in ["(-3)!", "(-3)!!", "((-3))!"] {
        let error = e.answer(q, &r).error.unwrap();
        assert_eq!(error.reason, unitcast::Reason::OutOfDomain);
        assert_eq!((error.span.start, error.span.end), (0, q.len()), "{q}");
    }
}

#[path = "support/measures.rs"]
mod measures;
#[path = "support/meets.rs"]
mod meets;
#[path = "support/stream.rs"]
mod stream;

#[test]
fn equal_exponents_preserve_the_order_of_the_written_dimensions() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (query, expected) in [
        ("10 m/s/50 / 5 kg / 0 L", "∞ s⁻¹·kg⁻¹·m⁻²"),
        ("3 * 20 quid * 10 km / 0 min", "∞ USD·m/s"),
        (
            "10 km / (3 h - 180 min) per $1.50 per mile * 8 km",
            "∞ m³/s/USD",
        ),
        ("cbrt(-27) / 360 deg / (90 deg - 90 deg)", "∞°⁻²"),
    ] {
        let result = e.answer(query, &r);
        assert_eq!(result.answers[0].text, expected, "{query}");
    }
}

#[path = "support/combined.rs"]
mod combined;

#[test]
fn a_ratio_of_two_stated_lengths_keeps_its_grouping() {
    let c = Catalog::load().unwrap();
    let r = request("en");
    let w = World::new(&c, &r);
    for (source, expected) in [
        ("1/3 + 1 month over 1 month", "1 ÷ 3 + (30 days/30 days)"),
        (
            "1.5 years for 1 month / 1 month",
            "1.5 × 365 days × (30 days/30 days)",
        ),
    ] {
        let tree = w.parse(source).unwrap();
        let stated = with_lengths(&w.eval, &tree);
        let printed = w.parser.print(&stated, &r.locale, &w.words);
        assert_eq!(printed.text, expected, "{source}");
        let again = w.parse(&printed.text).unwrap();
        assert_eq!(w.value(&tree), w.value(&again), "{source}");
    }
}
