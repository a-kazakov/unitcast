#![allow(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::unwrap_used
)]
//! A sum of units is its parts as they are written alone, and it can be typed again.
use std::collections::BTreeMap;
use unitcast::*;
use unitcast_catalog::{Catalog, language_codes};
use unitcast_parser::{PrintedWords, UnitPlace};

#[path = "support/batches.rs"]
mod batches;
#[path = "support/meets.rs"]
mod meets;
#[path = "support/mod.rs"]
mod support;
use support::{engine, request};

/// Units that are no set of the catalog, but a target can name them together.
/// The number is a long one for the last unit.
const TARGETS: [(&[&str], &str); 9] = [
    (&["miles", "feet"], "5279.5"),
    (&["years", "months"], "11.5"),
    (&["USD", "US cents"], "99"),
    (&["acres", "feet^2"], "21780"),
    (&["kilometers/hour", "centimeters/second"], "27.5"),
    (&["USD/hour", "US cents/hour"], "99"),
    (&["meters^3", "liters"], "999.5"),
    (&["liters/minute", "milliliters/hour"], "21600"),
    (&["meters^2/minute", "centimeters^2/hour"], "21600"),
];

struct Family {
    units: Vec<String>,
    long: &'static str,
}

fn families(c: &Catalog) -> Vec<Family> {
    let english = c.language("en").unwrap();
    c.sets
        .iter()
        .map(|set| Family {
            units: set
                .units
                .iter()
                .map(|id| english.name_of(id, UnitPlace::Alone))
                .collect(),
            long: "5.25",
        })
        .chain(TARGETS.iter().map(|(units, long)| Family {
            units: units.iter().map(|u| u.to_string()).collect(),
            long,
        }))
        .collect()
}

/// How often `amounts` has the same units, each time with other numbers.
const ROUNDS: usize = 6;

/// The whole family and each pair of its units, with numbers of several plural forms.
fn amounts(family: &Family) -> Vec<Vec<(&str, &str)>> {
    const WHOLE: [&str; 4] = ["1", "2", "5", "3"];
    const LAST: [&str; 4] = ["5", "2.5", "1", "2"];
    let mut units = vec![family.units.iter().map(String::as_str).collect::<Vec<_>>()];
    for (i, a) in family.units.iter().enumerate() {
        for b in family.units.iter().skip(i + 1) {
            units.push(vec![a, b]);
        }
    }
    units.dedup();
    let mut result = vec![];
    for units in units {
        for round in 0..WHOLE.len() {
            let parts = units.iter().enumerate().map(|(i, unit)| {
                let list = if i + 1 == units.len() { LAST } else { WHOLE };
                (list[(round + i) % list.len()], *unit)
            });
            result.push(parts.collect::<Vec<_>>());
        }
        let mut long = result.last().unwrap().clone();
        long[0].0 = "12345";
        long.last_mut().unwrap().0 = family.long;
        result.push(long.clone());
        long[0].0 = "-12345";
        result.push(long);
    }
    result
}

fn copy(a: &Answer) -> &str {
    let plain = a.copies.iter().find(|c| c.way == Way::WithUnits);
    plain.map_or(&a.text, |c| &c.text)
}

/// The amount in all units, in no order, whatever the spelling of the query.
fn value(e: &Engine, sign: &str, text: &str, r: &Request) -> String {
    let result = e.answer(text, r);
    if let Some(error) = result.error {
        return format!("{error:?}");
    }
    let mut answers = result
        .answers
        .into_iter()
        .map(|a| format!("{sign}{}", a.text))
        .collect::<Vec<_>>();
    answers.sort();
    answers.join(" | ")
}

#[derive(Default)]
struct Report {
    sums: usize,
    longer: usize,
    errors: Vec<String>,
}

/// A minus in front of the first number belongs to the whole sum.
fn query(parts: &[(&str, &str)]) -> String {
    let texts = parts.iter().map(|(n, unit)| format!("{n} {unit}"));
    let minus = parts[0].0.starts_with('-');
    texts
        .collect::<Vec<_>>()
        .join(if minus { " - " } else { " + " })
}

/// The sums that the parser does not read yet. A row has the target, the way
/// to copy, the languages and the numbers of the parts. The list may only get
/// shorter: the grammar that replaces the search of the parser empties it.
fn is_listed(target: &str, way: &str, code: &str, numbers: &str) -> bool {
    include_str!("fixtures/unread_sums.txt").lines().any(|row| {
        let row = row.split('|').collect::<Vec<_>>();
        row[..2] == [target, way]
            && (row[2] == "*" || row[2].split(' ').any(|c| c == code))
            && row[3].split(", ").any(|n| n == numbers)
    })
}

/// Whether a row is about this language and not about all of them.
fn is_named(target: &str, code: &str) -> bool {
    include_str!("fixtures/unread_sums.txt").lines().any(|row| {
        let row = row.split('|').collect::<Vec<_>>();
        row[0] == target && row[2].split(' ').any(|c| c == code)
    })
}

fn language(index: usize, code: &str, families: &[Family], report: &mut Report) {
    let r = request("en");
    let writer = engine(&["en"], code);
    let reader = engine(&[code], code);
    let first = |e: &Engine, text: &str| e.answer(text, &r).answers.into_iter().next();
    let translated = |text: &str| writer.answer(text, &r).parsed.unwrap().text;
    let mut alone = BTreeMap::new();
    // Each language has all units and all numbers, and all units have all numbers.
    let cases = families.iter().flat_map(amounts).enumerate();
    for (case, parts) in cases {
        let target = parts.iter().map(|p| p.1).collect::<Vec<_>>().join(" + ");
        let places = [index, case / ROUNDS, case % ROUNDS];
        if !meets::meets(ROUNDS, places) && !is_named(&target, code) {
            continue;
        }
        let source = query(&parts);
        let asked = translated(&format!("{source} to {target}"));
        let Some(sum) = first(&reader, &asked) else {
            report.errors.push(format!("{code} {asked}: no answer"));
            continue;
        };
        let (mut shown, mut copied) = (vec![], vec![]);
        for (n, unit) in &parts {
            let (text, plain) = alone
                .entry(format!("{n} {unit} to {unit}"))
                .or_insert_with_key(|query| {
                    let a = first(&writer, query).unwrap();
                    (copy(&a).to_owned(), a.text)
                })
                .clone();
            copied.push(text);
            shown.push(plain);
        }
        // The answers to a sum that is written out leave out the sum itself, so
        // the minus comes afterwards.
        let minus = if source.starts_with('-') { "−" } else { "" };
        let plus = source.trim_start_matches('-').replace(" - ", " + ");
        let expected = value(&reader, minus, &translated(&plus), &r);
        let read = |text: &str| value(&reader, "", text, &r) == expected;
        let is_read = read(&sum.text);
        // A longer name stands here only if the symbols alone are not read as
        // this sum, and the longer name is.
        if sum.text != shown.join(" ") || copy(&sum) != copied.join(" ") {
            if read(&shown.join(" ")) || !is_read {
                report.errors.push(format!("{code} {source}: {}", sum.text));
            }
            report.longer += 1;
        }
        for (way, text) in [("shown", sum.text.as_str()), ("copied", copy(&sum))] {
            report.sums += 1;
            let is_read = if text == sum.text {
                is_read
            } else {
                read(text)
            };
            let numbers = parts.iter().map(|p| p.0).collect::<Vec<_>>().join(" ");
            if is_read == is_listed(&target, way, code, &numbers) {
                let row = format!("{target}|{way}|{code}|{numbers}");
                report.errors.push(format!("{row}: read {is_read}"));
            }
        }
    }
}

#[test]
fn a_sum_is_its_parts_as_they_are_written_alone_in_every_language() {
    let families = families(&Catalog::load().unwrap());
    let codes = language_codes().enumerate().collect::<Vec<_>>();
    let reports = batches::run(&codes, 24, |codes| {
        let mut report = Report::default();
        for (index, code) in codes {
            language(*index, code, &families, &mut report);
        }
        report
    });
    let errors = reports.iter().flat_map(|r| &r.errors).collect::<Vec<_>>();
    assert!(errors.is_empty(), "{} {errors:#?}", errors.len());
    assert!(reports.iter().map(|r| r.sums).sum::<usize>() > 20 * codes.len());
    assert!(reports.iter().any(|r| r.longer > 0));
}

/// The abbreviations of a duration in one word have not changed in any language.
#[test]
fn joined_durations_are_still_read() {
    let rows = include_str!("fixtures/joined.txt")
        .lines()
        .map(|line| line.split_once('|').unwrap())
        .collect::<Vec<_>>();
    assert!(rows.len() > 60);
    let errors = batches::run(&rows, 24, |rows| {
        let r = request("en");
        let mut errors = vec![];
        for (code, text) in rows {
            let e = engine(&[code], "en");
            let expected = "1 week + 2 days + 3 hours + 4 minutes + 5.678 seconds";
            let line = e.answer(text, &r).parsed;
            let found = line.map_or_else(String::new, |line| line.text);
            if found != expected {
                errors.push(format!("{code} {text}: {found}"));
            }
        }
        errors
    })
    .concat();
    assert!(errors.is_empty(), "{errors:#?}");
}

/// What rounding carries is shown with any number of parts, and marked once.
#[test]
fn rounding_is_the_same_for_one_part_and_for_several() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, expected, rounded) in [
        ("1.99999 ft to yd+ft+in", "2 ft", true),
        ("-1.99999 ft to yd+ft+in", "−2 ft", true),
        ("4.99999 ft to yd+ft+in", "1 yd 2 ft", true),
        ("2 ft to yd+ft+in", "2 ft", false),
        ("-90 min to h+min", "−1 h 30 min", false),
        ("-5.5 ft to ft+in", "−5 ft 6 in", false),
        ("-4.99999 ft to yd+ft+in", "−1 yd 2 ft", true),
        ("1.9999 USD/h to USD/h + USD/day", "2.00 USD/h", true),
        ("5 ft to yd+ft+in", "1 yd 2 ft", false),
        (
            "1.1234 USD/min to USD/min + USD/h",
            "1.00 USD/min 7.40 USD/h",
            true,
        ),
        (
            "1.125 USD/min to USD/min + USD/h",
            "1.00 USD/min 7.50 USD/h",
            false,
        ),
    ] {
        let a = &e.answer(text, &r).answers[0];
        assert_eq!(
            (a.text.as_str(), a.rounded_at.is_some()),
            (expected, rounded),
            "{text}"
        );
    }
    let a = &e.answer("1.99999 ft to yd+ft+in", &r).answers[0];
    assert!(
        a.copies
            .iter()
            .chain(&a.precise())
            .any(|c| c.text.contains("1.99999"))
    );
}

/// The shown language decides how a sum is written, not the other active ones.
#[test]
fn other_active_languages_do_not_change_a_sum() {
    let codes = ["de", "es", "ar", "ko", "ja"];
    let errors = batches::run(&codes, 24, |codes| {
        let r = request("en");
        let mut errors = vec![];
        for code in codes {
            for query in [
                "82.2 arcsec to arcmin + arcsec",
                "1.0225° to ° + arcmin + arcsec",
                "694861 s to weeks + days + hours + minutes + seconds",
                "29 months to years + months",
            ] {
                let query = engine(&["en"], code).answer(query, &r).parsed.unwrap();
                let texts = [vec![*code], vec!["en", *code]].map(|active| {
                    let answers = engine(&active, code).answer(&query.text, &r).answers;
                    answers.first().map(|a| a.text.clone())
                });
                if texts[0].is_none() || texts.iter().any(|t| *t != texts[0]) {
                    errors.push(format!("{code} {}: {texts:?}", query.text));
                }
            }
        }
        errors
    })
    .concat();
    assert!(errors.is_empty(), "{errors:#?}");
}
