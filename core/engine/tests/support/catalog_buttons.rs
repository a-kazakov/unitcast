#![allow(clippy::unwrap_used, clippy::indexing_slicing)]
//! The corpus contributes compound keys which are absent from the unit table.
//! Exercise individual edits directly, including units outside a visible row.
use super::*;
use crate::{Rates, Request, locale_of};
use std::sync::{Arc, atomic::AtomicBool};

fn request(region: &str, count: usize) -> Request {
    let mut locale = locale_of("en").unwrap();
    locale.region = region.to_owned();
    let mut r = Request::new(
        locale,
        "2026-12-30T05:36:00Z".parse().unwrap(),
        "America/Los_Angeles",
        Rates::parse(include_str!("../../../data/corpus/rates-usd.json")).unwrap(),
    );
    r.count = count;
    r
}

/// Enough queries to have every word and sign of all of them, so every unit that they name.
fn queries_with_every_word() -> Vec<String> {
    let words = |query: &String| {
        let parts = query.split(|c: char| c.is_ascii_digit() || c.is_whitespace());
        parts.map(str::to_owned).collect::<Vec<_>>()
    };
    crate::roles::cover::cover(queries().into_iter().collect(), words)
}

fn queries() -> BTreeSet<String> {
    include_str!("../../../data/corpus/corpus.jsonl")
        .lines()
        .filter(|line| !line.is_empty())
        .map(|line| {
            let row: serde_json::Value = serde_json::from_str(line).unwrap();
            row["query"].as_str().unwrap().to_owned()
        })
        .collect()
}

#[test]
fn cancelling_an_isolated_word_does_not_change_the_next_edit() {
    let r = request("GB", 5);
    let engine = || Engine::new(vec!["en".into()], "en").unwrap();
    let fresh = engine();
    let (query, mut expected) = fresh.settings("", &r);
    fresh.versions(&query, &mut expected);
    let buttons = fresh.answer("", &r).buttons;

    for during_versions in [true, false] {
        let e = engine();
        let (mut q, mut prefs) = e.settings("", &r);
        let cancelled: Option<Arc<dyn unitcast_parser::Cancellation>> =
            Some(Arc::new(AtomicBool::new(true)));
        if during_versions {
            q.cancelled = cancelled;
            e.versions(&q, &mut prefs);
        } else {
            e.versions(&q, &mut prefs);
            q.cancelled = cancelled;
            e.buttons(&q, &prefs, &r, None, None, &Response::default());
        }
        let (q, mut next) = e.settings("", &r);
        e.versions(&q, &mut next);
        assert_eq!(next.versions, expected.versions);
        assert_eq!(e.answer("", &r).buttons, buttons);
    }
}

#[test]
fn distinct_labels_and_readable_symbols() {
    let e = Engine::new(vec!["en".into()], "en").unwrap();
    let dimension = |key: &str| {
        e.catalog
            .dimension(&e.catalog.expression(key).unwrap())
            .unwrap()
    };
    for region in ["US", "GB"] {
        let r = request(region, 24);
        let mut shown = BTreeSet::new();
        for query in queries_with_every_word() {
            let response = e.answer(&query, &r);
            let mut labels = BTreeSet::new();
            for answer in response.answers {
                assert!(
                    labels.insert(answer.label.clone()),
                    "{region}: {query} repeats {}",
                    answer.label
                );
                if let Some(key) = answer.key
                    && !answer.unit.is_empty()
                    && !answer
                        .unit
                        .split('/')
                        .skip(1)
                        .any(|s| s.starts_with(|c: char| c.is_ascii_digit()))
                {
                    shown.insert((answer.unit, e.usual_key(&key)));
                }
            }
        }
        assert!(shown.len() > 100);
        for (unit, key) in shown {
            let read = e.answer(&format!("5 {unit}"), &r);
            assert_eq!(
                read.units.len(),
                1,
                "{region}: {unit} ({key}) -> {:?}, {:?}",
                read.units,
                read.error
            );
            let id = e.usual_key(&read.units[0]);
            assert!(
                key == id || dimension(&key) != dimension(&id),
                "{region}: {unit} means {id}, expected {key}"
            );
        }
    }
}

#[test]
fn all_catalog_and_compound_buttons() {
    let e = Engine::new(vec!["en".into()], "en").unwrap();
    let r = request("US", 5);
    let mut seen = BTreeSet::new();
    let simple = e
        .catalog
        .units
        .iter()
        .map(|u| u.usual_id())
        .filter(|id| seen.insert((*id).to_string()))
        .collect::<Vec<_>>();
    let sets = e
        .catalog
        .sets
        .iter()
        .map(|s| s.key.as_str())
        .collect::<BTreeSet<_>>();
    let mut units = simple.iter().map(|s| s.to_string()).collect::<Vec<_>>();
    for query in queries_with_every_word() {
        let response = e.answer(&query, &r);
        for key in response
            .units
            .into_iter()
            .chain(response.answers.into_iter().filter_map(|a| a.key))
        {
            if !key.is_empty() && !key.starts_with(['~', '@']) && !sets.contains(key.as_str()) {
                let key = e.usual_key(&key);
                if seen.insert(key.clone()) {
                    units.push(key);
                }
            }
        }
    }
    let mut edited = e.settings("", &r).0;
    let mut by_dimension = BTreeMap::<_, Vec<_>>::new();
    let mut offered = BTreeMap::new();
    let mut empty = Vec::new();
    for key in &units {
        let unit = e.catalog.expression(key).unwrap();
        let dimension = e.catalog.dimension(&unit).unwrap();
        by_dimension.entry(dimension).or_default().push(key);
        if let Some(button) = e.after_number(key, &mut edited) {
            let text = format!("5 {}", button.text);
            let result = e.answer(&text, &r);
            assert_eq!(result.units, std::slice::from_ref(key), "{text}");
            if e.catalog.unit(key).is_some()
                && result
                    .answers
                    .iter()
                    .filter_map(|a| a.key.as_ref())
                    .any(|answer| e.usual_key(answer) != *key)
                && result.buttons.is_empty()
            {
                empty.push(text);
            }
            offered.insert(key, button.text);
        }
    }
    assert!(empty.is_empty(), "{empty:?}");
    assert!(simple.iter().all(|s| offered.contains_key(&s.to_string())));
    let missing = units
        .iter()
        .filter(|key| !offered.contains_key(key))
        .collect::<Vec<_>>();
    assert!(missing.len() < 10, "{missing:?}");
    assert_eq!(offered[&"inch".to_owned()], "in");

    let mut converted = 0usize;
    for keys in by_dimension.into_values() {
        for key in &keys {
            let Some(other) = keys
                .iter()
                .filter(|s| *s != key)
                .find_map(|s| offered.get(s))
            else {
                continue;
            };
            let amount = format!("5 {other}");
            let q = e.settings(&amount, &r).0;
            let parsed = e.parser.parse(&q).unwrap();
            let unit = e.catalog.expression(key).unwrap();
            if let Some(word) =
                e.after_amount(key, &unit, &parsed.tree.value, &amount, &mut q.clone())
            {
                converted = converted.saturating_add(1);
                let text = format!("{amount} {}", word.text);
                let response = e.answer(&text, &r);
                assert_eq!(
                    response.answers.first().and_then(|a| a.key.as_ref()),
                    Some(*key),
                    "{text}"
                );
            }
        }
    }
    assert!(
        converted > 1_000,
        "converted {converted} of {}",
        units.len()
    );
    let q = e.settings("5 ft", &r).0;
    let parsed = e.parser.parse(&q).unwrap();
    let unit = e.catalog.expression("inch").unwrap();
    assert_eq!(
        e.after_amount("inch", &unit, &parsed.tree.value, "5 ft", &mut q.clone())
            .unwrap()
            .text,
        "in"
    );
}
