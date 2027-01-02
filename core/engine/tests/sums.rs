#![allow(
    clippy::arithmetic_side_effects,
    clippy::indexing_slicing,
    clippy::unwrap_used
)]
//! A sum of units is written as its parts are alone, and it can be typed again.
use std::collections::{BTreeMap, BTreeSet};
use unitcast::*;
use unitcast_catalog::{Catalog, language_codes};
use unitcast_parser::{PrintedWords, UnitPlace};

#[path = "support/batches.rs"]
mod batches;
#[path = "support/mod.rs"]
mod support;
use support::{engine, request};

/// Units that are not a set of the catalog, but a target can name them together.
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

/// The whole family and each pair of its units, with numbers of several plural forms.
fn amounts(family: &Family) -> Vec<Vec<(&str, &str)>> {
    const WHOLE: [&str; 4] = ["1", "2", "5", "3"];
    const LAST: [&str; 4] = ["2.5", "1", "2", "5"];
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
    listed(e.answer(text, r), sign)
}

fn listed(result: Response, sign: &str) -> String {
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
    unread: BTreeSet<(String, String)>,
    errors: Vec<String>,
}

fn language(code: &str, families: &[Family], report: &mut Report) {
    let r = request("en");
    let writer = engine(&["en"], code);
    let reader = engine(&[code], code);
    let mut alone = BTreeMap::new();
    for family in families {
        for parts in amounts(family) {
            let source = parts
                .iter()
                .map(|(n, unit)| format!("{n} {unit}"))
                .collect::<Vec<_>>()
                .join(" + ");
            let target = parts.iter().map(|p| p.1).collect::<Vec<_>>().join(" + ");
            for sign in ["", "-"] {
                let signed = if sign.is_empty() {
                    source.clone()
                } else {
                    format!("-{}", source.replace(" + ", " - "))
                };
                let query = format!("{signed} to {target}");
                let query = writer.answer(&query, &r).parsed.unwrap().text;
                let sum = reader.answer(&query, &r);
                let Some(sum) = sum.answers.first() else {
                    report
                        .errors
                        .push(format!("{code} {query}: {:?}", sum.error));
                    continue;
                };
                let (mut shown, mut copied) = (vec![], vec![]);
                for (i, (n, unit)) in parts.iter().enumerate() {
                    let sign = if i == 0 { sign } else { "" };
                    let (text, plain) = alone
                        .entry(format!("{sign}{n} {unit} to {unit}"))
                        .or_insert_with_key(|query| {
                            let result = writer.answer(query, &r);
                            let a = &result.answers[0];
                            (a.text.clone(), copy(a).to_owned())
                        });
                    shown.push(text.clone());
                    copied.push(plain.clone());
                }
                let line = writer.answer(&source, &r).parsed.unwrap();
                let minus = if sign.is_empty() { "" } else { "−" };
                let expected = value(&reader, minus, &line.text, &r);
                let read = |text: &str| value(&reader, "", text, &r) == expected;
                // Only a symbol that means another unit when it is alone may
                // be a longer name here, and only if that helps.
                if sum.text != shown.join(" ") || copy(sum) != copied.join(" ") {
                    let ambiguous = parts.iter().zip(&shown).any(|((n, unit), part)| {
                        let line = writer.answer(&format!("{n} {unit}"), &r).parsed.unwrap();
                        let alone = part.trim_start_matches('−');
                        value(&reader, "", alone, &r) != value(&reader, "", &line.text, &r)
                    });
                    if !ambiguous || read(&shown.join(" ")) || !read(&sum.text) {
                        report.errors.push(format!("{code} {source}: {}", sum.text));
                    }
                    report.longer += 1;
                }
                for text in [sum.text.as_str(), copy(sum)] {
                    report.sums += 1;
                    if !read(text) {
                        report.unread.insert((target.clone(), code.to_owned()));
                    }
                }
            }
        }
    }
}

#[test]
fn a_sum_is_its_parts_as_they_are_written_alone_in_every_language() {
    let families = families(&Catalog::load().unwrap());
    let codes = language_codes().collect::<Vec<_>>();
    let reports = batches::run(&codes, 24, |codes| {
        let mut report = Report::default();
        for code in codes {
            language(code, &families, &mut report);
        }
        report
    });
    let errors = reports.iter().flat_map(|r| &r.errors).collect::<Vec<_>>();
    assert!(errors.is_empty(), "{} {errors:#?}", errors.len());
    assert!(reports.iter().map(|r| r.sums).sum::<usize>() > 400 * codes.len());
    assert!(reports.iter().any(|r| r.longer > 0));
    // The parser does not read these yet. A sum that it learns leaves the list.
    let mut unread = BTreeMap::<&str, Vec<&str>>::new();
    for (target, code) in reports.iter().flat_map(|r| &r.unread) {
        unread.entry(target).or_default().push(code);
    }
    let list = unread
        .into_iter()
        .map(|(target, mut found)| {
            found.sort();
            let all = found.len() == codes.len();
            let found = if all { "*".into() } else { found.join(" ") };
            format!("{target}|{found}\n")
        })
        .collect::<String>();
    assert_eq!(list, include_str!("fixtures/unread_sums.txt"));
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

/// The shown language decides a longer name, not the other active ones.
#[test]
fn a_symbol_of_another_unit_gives_way_to_a_longer_name() {
    let r = request("en");
    for (shown, expected) in [("en", "1 arcmin 22.2 arcsec"), ("de", "1′ 22.2″")] {
        for active in [vec!["en"], vec!["de", "en"], vec!["en", "de"]] {
            let e = engine(&active, shown);
            let first = |text: &str| e.answer(text, &r).answers[0].text.clone();
            assert_eq!(
                first("82.2 arcsec to arcmin + arcsec"),
                expected,
                "{active:?}"
            );
            assert_eq!(
                first("1.0225° to ° + arcmin + arcsec"),
                "1° 1′ 21″",
                "{active:?}"
            );
        }
    }
}
