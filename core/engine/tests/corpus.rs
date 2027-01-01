#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
#![allow(clippy::arithmetic_side_effects)]
mod support;
use serde_json::Value;
use std::collections::BTreeSet;
use support::*;
use unitcast_catalog::language_codes;

fn rows() -> impl Iterator<Item = Value> {
    include_str!("../../data/corpus/corpus.jsonl")
        .lines()
        .filter(|s| !s.trim().is_empty())
        .map(|s| serde_json::from_str(s).unwrap())
}

#[test]
fn every_row_and_every_dispute() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 5;
    let mut ids = BTreeSet::new();
    let mut stated = 0;
    let mut disputed = 0;
    let mut failures = vec![];
    for row in rows() {
        let q = row["query"].as_str().unwrap();
        let id = row["id"].as_str().unwrap();
        assert!(ids.insert((row["domain"].as_str().unwrap().to_owned(), id.to_owned())));
        let a = e.answer(q, &r);
        let reason = a.error.as_ref().map(|e| e.reason.code());
        if id == "82-25" {
            assert_eq!(row["error"], "unknown_word");
            assert_eq!(reason, Some("syntax"));
            disputed += 1;
            continue;
        }
        if reason != row["error"].as_str() {
            failures.push(format!(
                "{id}: {q:?} got {reason:?}, expected {}",
                row["error"]
            ));
            continue;
        }
        if reason.is_some() {
            continue;
        }
        assert!(!a.answers.is_empty(), "{id}");
        let mut labels = BTreeSet::new();
        let zero = a
            .answers
            .iter()
            .filter(|a| {
                a.kind == unitcast::Kind::Quantity && !matches!(a.unit.as_str(), "°C" | "°F" | "K")
            })
            .map(|a| a.number == "0")
            .collect::<BTreeSet<_>>();
        assert!(zero.len() <= 1, "{id} mixes zero and nonzero quantities");
        for answer in &a.answers {
            assert!(!answer.text.trim().is_empty(), "{id}");
            assert!(
                labels.insert(&answer.label),
                "{id} repeats {}",
                answer.label
            );
            assert!(!answer.copies.is_empty(), "{id}");
        }
        if let Some(expected) = row["answer"].as_str() {
            stated += 1;
            assert_eq!(a.answers[0].text, expected, "{id}");
            assert!(a.many_targets || a.answers.len() == 1, "{id}");
            assert!(e.answer(expected, &r).error.is_none(), "{id}");
        }
    }
    assert!(
        failures.is_empty(),
        "{} differences, first ones {:#?}",
        failures.len(),
        failures.iter().take(20).collect::<Vec<_>>()
    );
    assert_eq!((ids.len(), disputed), (3741, 1));
    assert!(stated > 50);
}

#[test]
fn parsed_lines_keep_their_meaning_with_either_clock() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 1;
    for hour24 in [false, true] {
        r.locale.hour24 = hour24;
        let mut checked = 0;
        for row in rows() {
            let q = row["query"].as_str().unwrap();
            let original = e.answer(q, &r);
            let Some(line) = original.parsed else {
                continue;
            };
            let again = e.answer(&line.text, &r);
            assert_eq!(
                again.parsed.as_ref().map(|p| &p.text),
                Some(&line.text),
                "{q}"
            );
            assert_eq!(
                again.error.as_ref().map(|e| e.reason),
                original.error.as_ref().map(|e| e.reason),
                "{q}"
            );
            checked += 1;
        }
        assert_eq!(checked, 3083);
    }
}

fn language_rows(code: &str) -> Vec<(String, String)> {
    let text = std::fs::read_to_string(format!("../data/corpus/languages/{code}.txt")).unwrap();
    let rows: Vec<_> = text
        .lines()
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.starts_with('#'))
        .map(|s| s.split_once('|').unwrap())
        .map(|(q, p)| (q.trim().to_owned(), p.trim().to_owned()))
        .collect();
    assert!(rows.len() >= 25, "{code}");
    rows
}

#[test]
fn all_language_rows_and_localized_round_trips() {
    let codes = language_codes().collect::<Vec<_>>();
    assert_eq!(codes.len(), 75);
    for code in codes.into_iter().filter(|c| *c != "en") {
        let mut r = request(code);
        r.now = "2026-12-30T18:00:00Z".parse().unwrap();
        r.zone = "Europe/Berlin".to_owned();
        r.count = 5;
        let english = engine(&[code], "en");
        let native = engine(&[code], code);
        for (q, expected) in language_rows(code) {
            let a = english.answer(&q, &r);
            let mut actual = a
                .parsed
                .unwrap_or_else(|| panic!("{code}: {q}: {:?}", a.error))
                .text;
            if actual.contains(['→', '←']) && a.answers.len() > 1 {
                let first = &a.answers[0];
                let target = if first.unit.is_empty() {
                    &first.text
                } else {
                    &first.unit
                };
                actual.push_str(&format!(" ({target})"));
            }
            assert_eq!(actual, expected, "{code}: {q}");
            let local = native.answer(&q, &r);
            let line = local.parsed.unwrap().text;
            let again = native.answer(&line, &r);
            assert_eq!(again.parsed.unwrap().text, line, "{code}: {q}");
            assert!(!local.answers.is_empty());
            for answer in local.answers {
                assert!(
                    native.answer(&answer.text, &r).error.is_none(),
                    "{code}: {q} -> {}",
                    answer.text
                );
            }
        }
    }
}

#[test]
fn english_keeps_its_answers_beside_every_language() {
    let mut r = request("en");
    r.count = 1;
    let english = engine(&["en"], "en");
    let queries = rows()
        .map(|row| row["query"].as_str().unwrap().to_owned())
        .chain(
            include_str!("fixtures/bilingual.txt")
                .lines()
                .map(str::to_owned),
        )
        .collect::<BTreeSet<_>>();
    let checked = queries
        .into_iter()
        .filter_map(|query| {
            let main = english.answer(&query, &r).answers.into_iter().next()?;
            Some((query, main.text))
        })
        .collect::<Vec<_>>();
    assert!(checked.len() > 2000);
    for code in language_codes().filter(|code| *code != "en") {
        let both = engine(&["en", code], "en");
        for (q, expected) in &checked {
            assert_eq!(
                both.answer(q, &r).answers.first().map(|a| &a.text),
                Some(expected),
                "{code}: {q}"
            );
        }
    }
}
