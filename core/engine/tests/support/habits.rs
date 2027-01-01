#![allow(
    clippy::arithmetic_side_effects,
    clippy::unwrap_used,
    clippy::indexing_slicing
)]
use super::*;
use crate::preferences::{signed, usual};
use serde_json::Value;
use std::collections::BTreeSet;
use unitcast_catalog::key;
use unitcast_evaluator::Evaluator;
use unitcast_number::{One, decimal, integer};
use unitcast_parser::{Parsed, Reading};

fn fixture() -> (Engine, Request) {
    let reader = Engine::new(vec!["en".into()], "en").unwrap();
    let mut request = Request::new(
        locale_of("en").unwrap(),
        "2026-12-30T05:36:00Z".parse().unwrap(),
        "America/Los_Angeles",
        Rates::parse(include_str!("../../../data/corpus/rates-usd.json")).unwrap(),
    );
    request.count = 5;
    (reader, request)
}

fn queries() -> BTreeSet<String> {
    include_str!("../../../data/corpus/corpus.jsonl")
        .lines()
        .filter(|s| !s.is_empty())
        .map(|s| {
            serde_json::from_str::<Value>(s).unwrap()["query"]
                .as_str()
                .unwrap()
                .to_owned()
        })
        .collect()
}

fn prefer(request: &mut Request, uses: impl IntoIterator<Item = (String, usize)>) {
    let scores = uses
        .into_iter()
        .map(|(key, n)| format!("{n}.0\t{}\t{key}", request.now.as_millisecond()))
        .collect::<Vec<_>>()
        .join("\n");
    request.favourites = Scores::decode(&scores);
}

fn readings(parsed: &Parsed) -> BTreeSet<&Reading> {
    parsed
        .ambiguous_words
        .iter()
        .flat_map(|w| &w.options)
        .collect()
}

fn stored(reading: &Reading) -> Option<String> {
    match reading {
        Reading::Unit(u) => u.count.is_one().then(|| key(&u.factors)),
        _ => signed(reading),
    }
}

#[test]
fn habits_can_override_case_and_region_but_not_the_context() {
    let (e, mut r) = fixture();
    for (q, unit, once, often) in [
        (
            "8 Gb in GB",
            "gigabyte",
            "8 gigabits → gigabytes",
            "8 gigabytes → gigabytes",
        ),
        (
            "5 GB at 10 MBps in s",
            "megabit/second",
            "5 gigabytes ÷ 10 megabytes/second → seconds",
            "5 gigabytes ÷ 10 megabits/second → seconds",
        ),
        ("5 pounds", "GBP", "5 pounds", "5 GBP"),
        ("5 lb", "GBP", "5 pounds", "5 pounds"),
        (
            "5 pounds 50 pence",
            "EGP",
            "5 GBP + 50 pence",
            "5 GBP + 50 pence",
        ),
    ] {
        for (uses, expected) in [(1, once), (20, often)] {
            prefer(&mut r, [(unit.into(), uses)]);
            let query = e.settings(q, &r).0;
            let tree = e.parser.parse(&query).unwrap().tree;
            assert_eq!(
                e.parser.print(&tree, &r.locale, &e.shown).text,
                expected,
                "{q}"
            );
        }
    }
    for (q, id, expected) in [
        ("$100 in EUR", "AUD", "100 AUD → EUR"),
        (
            "5 gal in liters",
            "imperial-gallon",
            "5 imperial gallons → liters",
        ),
    ] {
        prefer(&mut r, [(id.into(), 2)]);
        assert_eq!(e.answer(q, &r).parsed.unwrap().text, expected);
    }
}

#[test]
fn printed_meanings_survive_picks_and_scores() {
    let (e, mut r) = fixture();
    r.count = 1;
    let mut picks = 0;
    let mut habits = 0;
    let mut ambiguous = 0;
    let mut failures = Vec::new();
    for text in queries() {
        r.favourites = Scores::default();
        r.picks.clear();
        let q = e.settings(&text, &r).0;
        let Ok(original) = e.parser.parse(&q) else {
            continue;
        };
        let answer = e.answer(&text, &r);
        let Some(line) = answer.parsed else { continue };
        let compare = |r: &Request| {
            let answer = e.answer(&text, r);
            if answer.answers.is_empty() {
                return true;
            }
            let Some(line) = answer.parsed else {
                return false;
            };
            let mut typed = e.settings(&text, r).0;
            let Ok(before) = e.parser.parse(&typed) else {
                return false;
            };
            typed.text = line.text;
            typed.choices.clear();
            let eval = Evaluator::new(
                &e.catalog,
                &r.rates.values,
                e.parser.data.zones.name_of(&r.zone),
                r.zones.as_ref(),
            );
            e.parser.parse(&typed).is_ok_and(|again| {
                eval.with_lengths(&before.tree)
                    .same_meaning(&eval.with_lengths(&again.tree))
            })
        };
        for word in answer.menus {
            for option in word.options {
                picks += 1;
                r.picks = vec![Pick {
                    start: word.span.start,
                    end: word.span.end,
                    reading: option.reading,
                    default: false,
                }];
                if !compare(&r) {
                    failures.push(format!("{text} picked {:?}", r.picks))
                }
            }
        }
        r.picks.clear();
        for reading in readings(&original) {
            ambiguous += 1;
            let mut used = q.clone();
            used.preferred.insert(reading.clone(), 1.);
            let eval = Evaluator::new(
                &e.catalog,
                &r.rates.values,
                e.parser.data.zones.name_of(&r.zone),
                r.zones.as_ref(),
            );
            if let Ok(tree) = e.parser.parse(&used) {
                let shown = eval.with_lengths(&tree.tree);
                used.text = e.parser.print(&shown, &r.locale, &e.shown).text;
                if !e
                    .parser
                    .parse(&used)
                    .is_ok_and(|t| eval.with_lengths(&t.tree).same_meaning(&shown))
                {
                    failures.push(format!("{text} -> {}", used.text))
                }
            } else {
                failures.push(format!("{text} with {reading:?}"))
            }
            if let Some(key) = stored(reading) {
                prefer(&mut r, [(key.clone(), 20)]);
                if !compare(&r) {
                    failures.push(format!("{text} often {key}"))
                }
            }
        }
        let mut typed = q;
        typed.text = line.text;
        if let Ok(names) = e.parser.parse(&typed) {
            for key in readings(&names).into_iter().filter_map(stored) {
                habits += 1;
                prefer(&mut r, [(key.clone(), 1)]);
                if !compare(&r) {
                    failures.push(format!("{text} after {key}"))
                }
            }
        }
    }
    assert!(picks > 100 && habits > 100 && ambiguous > 100);
    assert!(
        failures.is_empty(),
        "{} cases {:#?}",
        failures.len(),
        failures.iter().take(12).collect::<Vec<_>>()
    );
}

fn rounds_to(text: &str, displayed: &str) -> bool {
    let number = |s: &str| decimal(&s.replace(',', "").replace('−', "-"));
    if let (Ok(actual), Ok(expected)) = (number(text), number(displayed)) {
        let (base, power) = displayed
            .split_once('e')
            .map_or((displayed, 0), |(b, p)| (b, p.parse::<i32>().unwrap()));
        let places = base.split_once('.').map_or(0, |(_, d)| d.len() as i32) - power;
        let scale = integer(10).pow(places);
        return (actual * &scale).round() == expected * scale;
    }
    text == displayed
}

#[test]
fn used_units_and_buttons_keep_the_calculation() {
    let (e, mut r) = fixture();
    let mut offered = 0;
    let mut used = BTreeSet::new();
    let mut failures = vec![];
    for q in queries() {
        r.favourites = Scores::default();
        let before = e.answer(&q, &r);
        if before.answers.is_empty() {
            continue;
        }
        used.extend(before.units.iter().cloned());
        let stored_key = |a: &Answer| {
            a.key
                .as_deref()
                .and_then(|k| e.catalog.expression(k))
                .map(|u| usual(&e.catalog, &u))
        };
        for button in before.buttons.unwrap_or_default() {
            let Some(expected) = before
                .answers
                .iter()
                .find(|a| stored_key(a).as_ref() == Some(&button.key))
            else {
                continue;
            };
            offered += 1;
            let typed = format!("{q} {}", button.text);
            let after = e.answer(&typed, &r);
            if !after.answers.first().is_some_and(|a| {
                stored_key(a).as_ref() == Some(&button.key)
                    && rounds_to(&a.number, &expected.number)
            }) {
                failures.push(typed)
            }
        }
        prefer(
            &mut r,
            before
                .units
                .iter()
                .enumerate()
                .map(|(i, k)| (k.clone(), 2 * (i + 1))),
        );
        if e.answer(&q, &r).parsed.map(|l| l.text) != before.parsed.map(|l| l.text) {
            failures.push(q)
        }
    }
    for name in ["/day", "USD/month", "nautical-mile"] {
        assert!(used.contains(name))
    }
    prefer(
        &mut r,
        used.into_iter().enumerate().map(|(i, k)| (k, 2 * (i + 1))),
    );
    for q in ["5 km", "5 per day", "90 degrees", "50 USD/h"] {
        assert!(!e.answer(q, &r).answers.is_empty())
    }
    assert!(offered > 1000, "{offered} edits");
    assert!(
        failures.is_empty(),
        "{} failures {:?}",
        failures.len(),
        failures.iter().take(10).collect::<Vec<_>>()
    );
}

#[path = "score.rs"]
mod score;
