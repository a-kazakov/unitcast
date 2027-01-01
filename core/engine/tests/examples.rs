#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
#![allow(clippy::arithmetic_side_effects)]
mod support;
use support::*;
use unitcast::*;
use unitcast_history::Scores;
use unitcast_number::decimal;

fn pairs(rows: &str) -> impl Iterator<Item = (&str, &str)> {
    rows.lines().map(|s| s.split_once(" | ").unwrap())
}

fn uses(keys: &str) -> Scores {
    let rows = keys
        .split(", ")
        .filter_map(|s| s.rsplit_once(' '))
        .map(|(key, n)| format!("{n}\t1798608960000\t{key}"))
        .collect::<Vec<_>>();
    Scores::decode(&rows.join("\n"))
}

fn check(engine: &Engine, r: &Request, query: &str, expected: &str, prefix: bool) {
    let answer = engine.answer(query, r);
    assert!(answer.error.is_none(), "{query}: {:?}", answer.error);
    let texts = answer
        .answers
        .iter()
        .map(|a| a.text.as_str())
        .collect::<Vec<_>>();
    let listed = expected
        .trim_end_matches(" · …")
        .split(" · ")
        .collect::<Vec<_>>();
    if prefix || expected.ends_with('…') {
        assert!(
            texts.starts_with(&listed),
            "{query}: {texts:?}, expected {listed:?}"
        );
    } else {
        assert_eq!(texts, listed, "{query}");
    }
}

#[test]
fn ordered_answers_and_multiple_targets() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 5;
    for (q, answers) in pairs(include_str!("fixtures/examples.txt")) {
        check(&e, &r, q, answers, false);
    }
    for (q, answers) in pairs(include_str!("fixtures/alternatives.txt")) {
        check(&e, &r, q, answers, true);
    }
    r.count = 24;
    for (q, answers) in pairs(include_str!("fixtures/places.txt")) {
        check(&e, &r, q, answers, false);
    }
    r.count = 1;
    assert_eq!(e.answer("now in Portland", &r).answers.len(), 2);
}

#[test]
fn scores_change_order_but_keep_named_products() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    for line in include_str!("fixtures/history.txt").lines() {
        let mut fields = line.split('|').map(str::trim);
        let q = fields.next().unwrap();
        r.favourites = uses(fields.next().unwrap());
        let expected = fields.next().unwrap();
        r.count = expected.split(" · ").count();
        check(&e, &r, q, expected, false);
    }
    r.count = 5;
    for scores in [
        "",
        "USD 16, CHF 14, kilometer 12, celsius 10, ampere*second 8, ampere*hour 6, second 4, ampere 2",
    ] {
        r.favourites = uses(scores);
        for (q, first) in pairs(include_str!("fixtures/products.txt")) {
            check(&e, &r, q, first, true);
        }
        check(&e, &r, "1 s * 3 A", "3 C · 0.83 mAh · 0.000833 Ah", false);
        check(&e, &r, "2 A * 5 h", "10 Ah · 10,000 mAh · 36,000 C", false);
    }
}

#[test]
fn printed_lengths_and_calendar_addition() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (q, expected) in pairs(include_str!("fixtures/periods.txt")) {
        let (line, answer) = expected.split_once(" | ").unwrap();
        let result = e.answer(q, &r);
        assert_eq!(result.parsed.unwrap().text, line, "{q}");
        assert_eq!(result.answers[0].label, answer, "{q}");
    }
    for (q, n) in [("1 year", 4), ("20 EUR/mo in EUR/day", 7)] {
        let result = e.answer(q, &r);
        assert_eq!(result.menus.len(), 1);
        assert_eq!(result.menus[0].options.len(), n);
    }
    for q in ["Jan 31 + 1 month", "today - 2 years", "1000 days in months"] {
        assert!(e.answer(q, &r).menus.is_empty(), "{q}");
    }
}

#[test]
fn exact_forms_are_short_proven_and_not_repetitions() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.rates.values.insert("EUR".into(), decimal("0.7").unwrap());
    for (q, expected) in pairs(include_str!("fixtures/exact.txt")) {
        let result = e.answer(q, &r);
        let a = result
            .answers
            .first()
            .unwrap_or_else(|| panic!("{q}: {:?}", result.error));
        assert_eq!(
            a.exact.as_ref().map(|x| x.text.as_str()).unwrap_or("-"),
            expected,
            "{q}"
        );
        if a.exact.is_some() {
            assert!(a.rounded_at.is_some(), "{q}");
        }
    }
}

#[test]
fn rounding_and_hundred_digits() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.rates
        .values
        .insert("EUR".into(), decimal("1.23456789").unwrap());
    for (q, expected) in pairs(include_str!("fixtures/rounded.txt")) {
        let mut a = e.answer(q, &r).answers.remove(0);
        if let Some(at) = a.rounded_at {
            a.text.insert(at, '≈');
        }
        assert_eq!(a.text, expected, "{q}");
    }
    let rows = include_str!("../../data/test/known-numbers.txt")
        .lines()
        .filter_map(|s| s.rsplit_once(" = "))
        .collect::<Vec<_>>();
    assert!(rows.len() > 30);
    for (q, n) in rows {
        let result = e.answer(q, &r);
        let copy = result.answers[0].precise.last().unwrap();
        assert_eq!(copy.digits, 100, "{q}");
        let mantissa = copy.text.split(['e', 'E']).next().unwrap();
        let digits = mantissa
            .chars()
            .filter(char::is_ascii_digit)
            .skip_while(|c| *c == '0')
            .count();
        assert_eq!(digits, 100, "{q}: {}", copy.text);
        assert_eq!(decimal(&copy.text).unwrap(), decimal(n).unwrap(), "{q}");
    }
}

#[test]
fn copy_texts_and_time_zone_offsets() {
    for (code, q, ways) in [
        (
            "en",
            "1234567.891 m in km",
            ["1234.57", "1234.57 km", "1,234.57 km"],
        ),
        (
            "de",
            "1234567,891 m in km",
            ["1234,57", "1234,57 km", "1.234,57 km"],
        ),
    ] {
        let e = engine(&[code, "en"], code);
        let r = request(code);
        let response = e.answer(q, &r);
        assert_eq!(
            response.answers[0]
                .copies
                .iter()
                .map(|c| c.text.as_str())
                .collect::<Vec<_>>(),
            ways
        );
    }
    for code in ["en", "ar"] {
        let e = engine(&[code, "en"], code);
        let r = request(code);
        for (q, expected) in [
            (
                "dec 30 2026 19:50 UTC in Tokyo",
                "2026-12-31T04:50:00+09:00 2026-12-30T19:50:00Z 1798660200",
            ),
            (
                "jul 1 1960 12:00 UTC in New York",
                "1960-07-01T08:00:00-04:00 1960-07-01T12:00:00Z -299851200",
            ),
            (
                "dec 30 2026 19:50 UTC in UTC",
                "2026-12-30T19:50:00Z 1798660200",
            ),
        ] {
            let a = e.answer(q, &r).answers.remove(0);
            assert_eq!(a.copies[0].text, a.text);
            assert_eq!(
                a.copies
                    .iter()
                    .skip(1)
                    .map(|x| x.text.as_str())
                    .collect::<Vec<_>>()
                    .join(" "),
                expected
            );
        }
    }
}

#[test]
fn affine_scales_cannot_be_multiplied_or_offered_for_charge() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, parsed) in [
        ("20 C * 2", "20 coulombs × 2"),
        ("20 C + 5 C", "20 degrees Celsius + 5 degrees Celsius"),
    ] {
        assert_eq!(e.answer(text, &r).parsed.unwrap().text, parsed);
    }
    assert_eq!(e.answer("20 °C/min * 3 min", &r).answers[0].text, "60 °C");
    for text in [
        "20 °C * 2",
        "2 * 70 °F",
        "20 °C / 2 V",
        "10% of 20 °C",
        "20 °C + 10%",
        "sqrt(20 °C)",
        "-(20 °C + 5 °C)",
    ] {
        assert_eq!(
            e.answer(text, &r).error.unwrap().reason,
            Reason::IncompatibleUnits,
            "{text}"
        );
    }
    let result = e.answer("3 C / 1 s", &r);
    assert_eq!(result.menus.len(), 1);
    assert_eq!(
        result.menus[0]
            .options
            .iter()
            .map(|o| o.reading.as_str())
            .collect::<Vec<_>>(),
        ["1*coulomb^1", "1*cup^1", "1*light-speed^1"]
    );
}
