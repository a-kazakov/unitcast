#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
#![allow(clippy::arithmetic_side_effects)]
#[path = "support/batches.rs"]
mod batches;
#[path = "support/cover.rs"]
mod cover;
#[path = "support/pool.rs"]
mod pool;
mod support;
use crate::vocabulary::{Phrases, words_of};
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
            // The parser does not read every sum yet, see `unread_sums.txt`.
            let again = e.answer(expected, &r).error.map(|e| e.reason.code());
            assert_eq!(again, row["answer_error"].as_str(), "{id}");
        }
    }
    assert!(
        failures.is_empty(),
        "{} differences, first ones {:#?}",
        failures.len(),
        failures.iter().take(20).collect::<Vec<_>>()
    );
    assert_eq!((ids.len(), disputed), (3914, 1));
    assert!(stated > 50);
}

#[test]
fn parsed_lines_keep_their_meaning_with_either_clock() {
    let rows = rows().collect::<Vec<_>>();
    let checked = batches::run(&rows, 24, lines_keep_their_meaning);
    assert_eq!(checked.iter().map(|c| c.0).sum::<usize>(), 3264);
    assert!(checked.iter().map(|c| c.1).sum::<usize>() > 200);
}

/// How many lines there are, and how many of them have a time, which the other clock writes in another way.
fn lines_keep_their_meaning(rows: &[Value]) -> (usize, usize) {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 1;
    let (mut lines, mut times) = (0, 0);
    // Many queries have the same line, or are their own line already.
    let mut typed = BTreeSet::new();
    for row in rows {
        let q = row["query"].as_str().unwrap();
        r.locale.hour24 = false;
        let original = e.answer(q, &r);
        let Some(line) = &original.parsed else {
            continue;
        };
        lines += 1;
        let reason = original.error.as_ref().map(|e| e.reason.code());
        if line.text != q && typed.insert((line.text.clone(), reason)) {
            check_line(&e, &r, q, &original);
        }
        let has_time = [&line.text, q].iter().any(|text| {
            text.contains(':') || words_of(text).iter().any(|w| ["am", "pm"].contains(&&**w))
        });
        if has_time {
            times += 1;
            r.locale.hour24 = true;
            check_line(&e, &r, q, &e.answer(q, &r));
        }
    }
    (lines, times)
}

fn check_line(e: &unitcast::Engine, r: &unitcast::Request, q: &str, original: &unitcast::Response) {
    let line = original.parsed.as_ref().map(|p| &p.text);
    let again = e.answer(line.unwrap(), r);
    assert_eq!(again.parsed.as_ref().map(|p| &p.text), line, "{q}");
    assert_eq!(
        again.error.as_ref().map(|e| e.reason),
        original.error.as_ref().map(|e| e.reason),
        "{q}"
    );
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

// Keep one parser per worker and language. Report the complete set of
// regressions, since a spelling can have an effect in several languages.
fn each_language(limit: usize, check: impl Fn(&str) -> Vec<String> + Sync) {
    let codes: Vec<_> = language_codes().skip(1).collect();
    assert_eq!(codes.len(), 74);
    let errors: Vec<String> = pool::map(codes, limit, check)
        .into_iter()
        .flatten()
        .collect();
    assert!(
        errors.is_empty(),
        "{} failures\n{}",
        errors.len(),
        errors.join("\n")
    );
}

#[test]
fn all_language_rows_and_localized_round_trips() {
    each_language(24, |code| {
        let mut errors = vec![];
        let mut r = request(code);
        r.now = "2026-12-30T18:00:00Z".parse().unwrap();
        r.zone = "Europe/Berlin".to_owned();
        r.count = 5;
        let english = engine(&[code], "en");
        let native = engine(&[code], code);
        let mut retyped = BTreeSet::new();
        let mut lines = BTreeSet::new();
        for (q, expected) in language_rows(code) {
            let a = english.answer(&q, &r);
            let mut actual = a
                .parsed
                .map(|p| p.text)
                .unwrap_or_else(|| format!("{:?}", a.error));
            if (actual.contains(['→', '←']) || a.many_targets) && a.answers.len() > 1 {
                let first = &a.answers[0];
                let target = if first.unit.is_empty() {
                    &first.text
                } else {
                    &first.unit
                };
                actual.push_str(&format!(" ({target})"));
            }
            if actual != expected {
                errors.push(format!("{code} {q}: {actual} vs {expected}"))
            }
            let local = native.answer(&q, &r);
            if local.answers.is_empty() {
                errors.push(format!("{code} {q}: no local answer {:?}", local.error))
            }
            // The same words with another number are read in the same way.
            let without_digits = |text: &str| text.replace(|c: char| c.is_ascii_digit(), "");
            match local.parsed {
                None => errors.push(format!("{code} {q}: missing parsed line")),
                Some(p) if lines.insert(without_digits(&p.text)) => {
                    let again = native.answer(&p.text, &r);
                    let typed = again.parsed.map(|l| l.text);
                    if typed.as_ref() != Some(&p.text) {
                        errors.push(format!(
                            "{code} {q}: {} -> {typed:?} {:?}",
                            p.text, again.error
                        ));
                    }
                }
                Some(_) => {}
            }
            for (place, answer) in local.answers.into_iter().enumerate() {
                // Whether an answer can be typed depends on its unit, and on its place above or below the others.
                if !retyped.insert((answer.kind as u8, answer.unit, place.min(1))) {
                    continue;
                }
                if let Some(err) = native.answer(&answer.text, &r).error {
                    errors.push(format!("{code} {q} -> {} {err:?}", answer.text));
                }
            }
        }
        errors
    });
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
    // The other language can only change a query that has a word with another meaning in it. Each such word is in one
    // query beside each language, the rows of earlier faults are beside all of them, and every query is beside one.
    let faults = include_str!("fixtures/bilingual.txt")
        .lines()
        .collect::<BTreeSet<_>>();
    let words = checked
        .iter()
        .map(|(query, _)| words_of(query))
        .collect::<Vec<_>>();
    each_language(24, |code| {
        let known = Phrases::of(code);
        let turn = language_codes().position(|c| c == code).unwrap();
        let queries = checked.iter().zip(&words).enumerate().collect::<Vec<_>>();
        let queries = cover::cover(queries, |(i, ((query, _), words))| {
            let mut keys = known.within(words);
            if faults.contains(query.as_str()) || i % 74 == turn % 74 {
                keys.push(format!("row {i}"));
            }
            keys
        });
        let both = engine(&["en", code], "en");
        let mut errors = vec![];
        for (_, ((q, expected), _)) in queries {
            let response = both.answer(q, &r);
            let actual = response.answers.first().map(|a| &a.text);
            if actual != Some(expected) {
                errors.push(format!("{code} {q}: {actual:?} vs {expected}"));
            }
        }
        errors
    });
}

#[test]
fn common_questions_have_the_listed_parsed_line_and_first_answer() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 5;
    let mut checked = 0;
    let mut answered = 0;
    let mut failures = vec![];
    for line in include_str!("../../data/corpus/parity.txt")
        .lines()
        .filter(|s| !s.is_empty() && !s.starts_with('#'))
    {
        let mut fields = line.split(" | ");
        let group = fields.next().unwrap();
        let q = fields.next().unwrap();
        let a = e.answer(q, &r);
        let actual = match (a.parsed, a.answers.first()) {
            (Some(p), Some(first)) => {
                answered += 1;
                format!("{group} | {q} | {} | {}", p.text, first.text)
            }
            _ => format!("{group} | {q}"),
        };
        if actual != line {
            failures.push((line, actual, a.error));
        }
        checked += 1;
    }
    assert_eq!(checked, 45);
    assert!(failures.is_empty(), "{failures:?}");
    assert!(answered * 10 >= 9 * checked);
}
