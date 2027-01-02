#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
#![allow(clippy::arithmetic_side_effects)]
#[path = "support/batches.rs"]
mod batches;
#[path = "support/pool.rs"]
mod pool;
#[path = "support/sample.rs"]
mod sample;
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
    for hour24 in [false, true] {
        let checked = batches::run(&rows, 24, |batch| lines_keep_their_meaning(batch, hour24));
        assert_eq!(checked.iter().sum::<usize>(), 3263);
    }
}

fn lines_keep_their_meaning(rows: &[Value], hour24: bool) -> usize {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 1;
    r.locale.hour24 = hour24;
    let mut checked = 0;
    for row in rows {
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
    checked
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
            if let Some(p) = local.parsed {
                let again = native.answer(&p.text, &r);
                let typed = again.parsed.map(|l| l.text);
                if typed.as_ref() != Some(&p.text) {
                    errors.push(format!(
                        "{code} {q}: {} -> {typed:?} {:?}",
                        p.text, again.error
                    ));
                }
            } else {
                errors.push(format!("{code} {q}: missing parsed line"))
            }
            for answer in local.answers {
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
    each_language(24, |code| {
        let both = engine(&["en", code], "en");
        let language = language_codes().position(|c| c == code).unwrap();
        let mut errors = vec![];
        let sample = checked.iter().enumerate();
        for (_, (q, expected)) in sample.filter(|(i, _)| sample::takes(language, *i)) {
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
