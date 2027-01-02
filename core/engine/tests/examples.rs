#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
#![allow(clippy::arithmetic_side_effects)]
#[path = "support/batches.rs"]
mod batches;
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
    std::sync::Arc::make_mut(&mut r.rates)
        .values
        .insert("EUR".into(), decimal("0.7").unwrap());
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
        let offered = a.copies.iter().any(|c| c.way == Way::Exact);
        assert_eq!(offered, a.exact.is_some(), "{q}");
        if let Some(exact) = &a.exact {
            let decimal = a.copies.first().unwrap().text.trim_end_matches('0');
            let shorter = exact.number.chars().count() < decimal.chars().count();
            assert!(a.rounded_at.is_some() || shorter, "{q}");
        }
    }
}

#[test]
fn rounding_and_hundred_digits() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    std::sync::Arc::make_mut(&mut r.rates)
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
        let copy = result.answers[0].precise().pop().unwrap();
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

#[test]
fn every_convertible_unit_with_peers_has_nonzero_alternatives() {
    use unitcast_catalog::Catalog;
    use unitcast_parser::{PrintedWords, UnitPlace};
    let e = engine(&["en"], "en");
    let c = Catalog::load().unwrap();
    let words = c.language("en").unwrap();
    let mut r = request("en");
    r.count = 5;
    let batches = batches::run(&c.units, 8, |units| {
        let mut failures = Vec::new();
        let mut checked = 0usize;
        for u in units {
            if u.dimension.0.is_empty() && u.traits.turning.is_none() {
                continue;
            }
            if c.units
                .iter()
                .filter(|v| v.dimension == u.dimension)
                .take(3)
                .count()
                < 3
            {
                continue;
            }
            for amount in ["2", "2000000"] {
                let text = format!("{amount} {}", words.name_of(&u.id, UnitPlace::Alone));
                let a = e.answer(&text, &r);
                if a.answers.len() < 2
                    || a.answers
                        .iter()
                        .any(|row| row.key.as_ref() == Some(&u.id) || row.number == "0")
                {
                    failures.push((
                        text,
                        a.error,
                        a.answers.into_iter().map(|a| a.text).collect::<Vec<_>>(),
                    ));
                }
                checked += 1;
            }
        }
        (checked, failures)
    });
    let checked: usize = batches.iter().map(|(count, _)| *count).sum();
    let failures = batches
        .into_iter()
        .flat_map(|(_, failures)| failures)
        .collect::<Vec<_>>();
    assert!(checked > 500);
    assert!(
        failures.is_empty(),
        "{} problems: {:?}",
        failures.len(),
        failures.iter().take(8).collect::<Vec<_>>()
    );
}

#[test]
fn calendar_choices_and_their_use_in_prices_and_targets() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 5;
    let pick = |text: &str, indices: &[usize]| {
        let mut r = r.clone();
        r.picks = e
            .answer(text, &r)
            .menus
            .into_iter()
            .zip(indices)
            .map(|(m, &i)| Pick {
                start: m.span.start,
                end: m.span.end,
                reading: m.options[i].reading.clone(),
                default: false,
            })
            .collect();
        assert_eq!(indices.len(), r.picks.len());
        e.answer(text, &r)
    };
    let history = |q: &str, i| {
        let a = pick(q, &[i]);
        uses(
            &a.units
                .iter()
                .rev()
                .zip(1..)
                .map(|(u, n)| format!("{u} {}", n * 2))
                .collect::<Vec<_>>()
                .join(", "),
        )
    };
    let menus = e.answer("60000 USD/year * 1 month", &r).menus;
    assert_eq!(menus.len(), 2);
    for (m, names) in menus.iter().zip([
        &["365 days", "366 days", "365.25 days", "365.2425 days"][..],
        &[
            "30 days",
            "31 days",
            "28 days",
            "29 days",
            "365/12 days",
            "365.25/12 days",
            "365.2425/12 days",
        ][..],
    ]) {
        assert_eq!(
            m.options
                .iter()
                .map(|o| o.name.as_str())
                .collect::<Vec<_>>(),
            names
        );
    }
    for (text, i, line) in [
        ("1 year in days", 1, "366 days → days"),
        ("20 EUR/mo in EUR/day", 1, "20 EUR/31 days → EUR/day"),
        ("1 month in hours", 4, "365/12 days → hours"),
        ("1 month in hours", 5, "365.25/12 days → hours"),
        ("1 month in hours", 6, "365.2425/12 days → hours"),
    ] {
        let selected = pick(text, &[i]);
        assert_eq!(selected.parsed.unwrap().text, line);
        let typed = e.answer(line, &r);
        assert_eq!(typed.answers[0].text, selected.answers[0].text, "{line}");
    }
    assert_eq!(pick("1 year in days", &[1]).answers[0].text, "366 days");
    for (i, j, label) in [
        (1, 2, "1.9 mo (31 days)"),
        (2, 1, "2.11 mo (28 days)"),
        (1, 1, "2 mo"),
    ] {
        assert_eq!(pick("1 month + 1 month", &[i, j]).answers[0].label, label);
    }
    let labels = |text: &str| {
        e.answer(text, &r)
            .answers
            .into_iter()
            .map(|a| a.label)
            .collect::<Vec<_>>()
    };
    assert_eq!(
        labels("1000 days in months"),
        [
            "33.33 mo (30 days)",
            "32.26 mo (31 days)",
            "35.71 mo (28 days)",
            "34.48 mo (29 days)",
            "32.88 mo (365/12 days)",
            "32.85 mo (365.25/12 days)",
            "32.85 mo (365.2425/12 days)"
        ]
    );
    assert_eq!(
        &labels("20 USD/month in USD/3 months")[..2],
        ["60.00 USD/3 mo (30 days)", "62.00 USD/3 mo (31 days)"]
    );
    assert_eq!(labels("400 days to years+months").len(), 5);
    assert_eq!(
        &labels("400 days to years+months")[..2],
        [
            "1 yr 1.17 mo (365 days; 30 days)",
            "1 yr 1.13 mo (366 days; 30 days)"
        ]
    );
    assert!(labels("100 days").contains(&"3.33 mo (30 days)".into()));
    for label in ["243.33 USD/yr (365 days)", "18.75 EUR/mo"] {
        assert!(labels("20 USD/mo").iter().any(|s| s == label));
    }
    let yearly = history("1 year in days", 3);
    let price = history("310 USD/month in USD/day", 1);
    let leap = history("366 USD/year in USD/day", 1);
    r.favourites = yearly;
    for (q, line) in [
        ("1 year in days", "365.2425 days → days"),
        ("1 decade in days", "3652.425 days → days"),
        ("3 months", "3 × 30 days"),
        ("1000 days in years", "1000 days → years (365.2425 days)"),
    ] {
        assert_eq!(e.answer(q, &r).parsed.unwrap().text, line);
    }
    assert_eq!(
        e.answer("1000 days in years", &r).answers[0].label,
        "2.74 yr (365.2425 days)"
    );
    r.favourites = Scores::decode(&format!(
        "{}\n9.0\t1798608960000\tyear",
        r.favourites.encode()
    ));
    assert_eq!(
        e.answer("1 year in days", &r).parsed.unwrap().text,
        "365 days → days"
    );
    r.favourites = price;
    assert_eq!(
        e.answer("310 USD/month in USD/day", &r)
            .parsed
            .unwrap()
            .text,
        "310 USD/31 days → USD/day"
    );
    assert_eq!(e.answer("1 month", &r).parsed.unwrap().text, "31 days");
    r.favourites = leap;
    assert_eq!(
        e.answer("366 USD/year in USD/day", &r).answers[0].text,
        "1.00 USD/day"
    );
}

#[test]
fn written_numbers_and_independent_calendar_lengths() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 5;
    for (query, value) in [
        ("1994 in roman numerals", "MCMXCIV"),
        ("2026 in roman numerals", "MMXXVI"),
        ("0.375 as a fraction", "3/8"),
        ("-1/3 as a fraction", "−1/3"),
    ] {
        let a = e.answer(query, &r);
        assert_eq!(a.answers.len(), 1, "{query}");
        assert_eq!(a.answers[0].text, value);
    }
    for q in [
        "0 in roman numerals",
        "4000 in roman numerals",
        "2.5 in roman numerals",
        "pi as a fraction",
    ] {
        assert_eq!(
            e.answer(q, &r).error.unwrap().reason,
            unitcast::Reason::OutOfDomain,
            "{q}"
        );
    }
    let a = e.answer("400 days to years+months", &r);
    assert_eq!(a.answers.len(), 5);
    assert!(a.answers[0].label.contains("365 days; 30 days"));
    for answer in a.answers.iter().skip(1) {
        assert_ne!(
            answer.label.contains("365 days"),
            answer.label.contains(" 30 days"),
            "{}",
            answer.label
        );
    }
}

#[test]
fn a_spaced_division_ends_a_list_before_a_grouped_number() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for q in ["average of 50,100 /1,000", "average of 50,100 / 1,000"] {
        let a = e.answer(q, &r);
        assert_eq!(a.parsed.unwrap().text, "average(50, 100) ÷ 1000", "{q}");
        assert_eq!(a.answers[0].text, "0.075", "{q}");
    }
}

#[test]
fn a_counted_denominator_is_not_an_ordinary_member_of_a_unit_system() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let a = e.answer("(5 g/ml in g/100ml) / (£0.25/kWh * 3.1 kWh)", &r);
    assert_eq!(
        a.answers
            .iter()
            .take(5)
            .map(|row| row.unit.as_str())
            .collect::<Vec<_>>(),
        [
            "g/100 mL/GBP",
            "g/100 mL/USD",
            "g/100 mL/EUR",
            "lb/100 mL/GBP",
            "g/cup/GBP"
        ]
    );
}
