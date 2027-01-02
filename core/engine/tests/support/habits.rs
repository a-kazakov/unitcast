#![allow(
    clippy::arithmetic_side_effects,
    clippy::unwrap_used,
    clippy::indexing_slicing
)]
use super::*;
use crate::{
    names::with_lengths,
    preferences::{signed, usual},
    session::evaluate,
};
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

fn queries() -> Vec<String> {
    include_str!("../../../data/corpus/corpus.jsonl")
        .lines()
        .filter(|s| !s.is_empty())
        .map(|s| {
            serde_json::from_str::<Value>(s).unwrap()["query"]
                .as_str()
                .unwrap()
                .to_owned()
        })
        .collect::<BTreeSet<_>>()
        .into_iter()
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
                e.parser.print(&tree, &r.locale, &*e.shown).text,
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
    let (mut picks, mut habits, mut ambiguous) = (0, 0, 0);
    let mut failures = vec![];
    for (p, h, a, errors) in roles::pool::map(queries().chunks(256), 24, check_meanings) {
        picks += p;
        habits += h;
        ambiguous += a;
        failures.extend(errors);
    }
    assert!(picks > 100 && habits > 100 && ambiguous > 100);
    assert!(
        failures.is_empty(),
        "{} cases {:#?}",
        failures.len(),
        failures
    );
}

/// A word of a query with what stands on each side of it. All numbers are alike.
fn around(text: &str, span: unitcast_parser::Span) -> [String; 2] {
    let text = text.encode_utf16().collect::<Vec<_>>();
    let part = |range| String::from_utf16_lossy(text.get(range).unwrap_or_default());
    let before = without_numbers(&part(0..span.start));
    let after = without_numbers(&part(span.end..text.len()));
    let word = part(span.start..span.end);
    let left = before.trim_end().rsplit(' ').next().unwrap_or_default();
    let right = after.trim_start().split(' ').next().unwrap_or_default();
    [format!("{left} {word} _"), format!("_ {word} {right}")]
}

/// What was asked already.
#[derive(Default)]
struct Met {
    pairs: BTreeSet<String>,
    turn: usize,
}

impl Met {
    /// Whether one of the pairs is new. All of them are known after that.
    fn is_new(&mut self, pairs: impl IntoIterator<Item = String>) -> bool {
        let pairs = pairs.into_iter();
        pairs.filter(|pair| self.pairs.insert(pair.clone())).count() > 0
    }

    /// Whether to ask for a meaning beside these words. Each meaning is asked at least once, and a new pair of it with
    /// a word every fourth time.
    fn is_due(&mut self, meaning: &str, words: impl IntoIterator<Item = String>) -> bool {
        let is_first = self.is_new([meaning.to_owned()]);
        if !self.is_new(words.into_iter().map(|word| format!("{word} {meaning}"))) {
            return false;
        }
        self.turn += 1;
        is_first || self.turn.is_multiple_of(4)
    }
}

/// The words and signs of a query, with `0` for each number.
fn without_numbers(text: &str) -> String {
    let mut out = String::new();
    for c in text.chars() {
        if !c.is_ascii_digit() {
            out.push(c);
        } else if !out.ends_with('0') {
            out.push('0');
        }
    }
    out.replace("0.0", "0").replace("0,0", "0")
}

fn check_meanings(batch: &[String]) -> (usize, usize, usize, Vec<String>) {
    let (e, mut r) = fixture();
    r.count = 1;
    let mut picks = 0;
    let mut habits = 0;
    let mut ambiguous = 0;
    let mut failures = Vec::new();
    // What another reading of a word does depends on the word and on its neighbours. The queries of a batch are similar.
    let mut met = Met::default();
    for text in batch {
        if !met.is_new([without_numbers(text)]) {
            continue;
        }
        r.favourites = Scores::default();
        r.picks.clear();
        let q = e.settings(text, &r).0;
        let Ok(original) = e.parser.parse(&q) else {
            continue;
        };
        let answer = e.answer(text, &r);
        let Some(line) = answer.parsed else { continue };
        let compare = |r: &Request| {
            let answer = e.answer(text, r);
            if answer.answers.is_empty() {
                return true;
            }
            let Some(line) = answer.parsed else {
                return false;
            };
            let mut typed = e.settings(text, r).0;
            let eval = Evaluator::new(
                &e.catalog,
                &r.rates.values,
                e.parser.data.zones.name_of(&r.zone),
                r.zones.as_ref(),
            );
            // A successful answer may use the next reading when the first
            // tree is grammatically sound but cannot be evaluated.
            let Ok(before) = e
                .parser
                .analyze(&typed)
                .and_then(|a| a.read_matching(|tree| evaluate(&eval, tree).is_ok()))
            else {
                return false;
            };
            typed.text = line.text;
            typed.choices.clear();
            e.parser.parse(&typed).is_ok_and(|again| {
                with_lengths(&eval, &before.tree).same_meaning(&with_lengths(&eval, &again.tree))
            })
        };
        for word in answer.menus {
            for option in word.options {
                let meaning = format!("pick {}", option.reading);
                if !met.is_due(&meaning, around(text, word.span)) {
                    continue;
                }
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
        let spans = &original.ambiguous_words;
        for reading in readings(&original) {
            let places = spans.iter().filter(|w| w.options.contains(reading));
            let words = places.flat_map(|w| around(text, w.span));
            if !met.is_due(&format!("{reading:?}"), words) {
                continue;
            }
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
                let shown = with_lengths(&eval, &tree.tree);
                used.text = e.parser.print(&shown, &r.locale, &*e.shown).text;
                if !e
                    .parser
                    .parse(&used)
                    .is_ok_and(|t| with_lengths(&eval, &t.tree).same_meaning(&shown))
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
        // Lines that only differ in their numbers have the same words.
        if met.is_new([without_numbers(&typed.text)])
            && let Ok(names) = e.parser.parse(&typed)
        {
            let printed = names.ambiguous_words.iter().flat_map(|word| {
                let keys = word.options.iter().filter_map(stored);
                keys.map(|key| (around(&typed.text, word.span), key))
            });
            for (words, key) in printed {
                if !met.is_due(&key, words) {
                    continue;
                }
                habits += 1;
                prefer(&mut r, [(key.clone(), 1)]);
                if !compare(&r) {
                    failures.push(format!("{text} after {key}"))
                }
            }
        }
    }
    (picks, habits, ambiguous, failures)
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
    for (count, units, errors) in batches::run(&queries(), 24, check_buttons) {
        offered += count;
        used.extend(units);
        failures.extend(errors);
    }
    for name in ["/day", "USD/month", "nautical-mile"] {
        assert!(used.contains(name))
    }
    prefer(
        &mut r,
        used.iter()
            .rev()
            .cloned()
            .enumerate()
            .map(|(i, k)| (k, 2 * (i + 1))),
    );
    for q in ["5 km", "5 per day", "90 degrees", "50 USD/h"] {
        let result = e.answer(q, &r);
        assert!(!result.answers.is_empty());
        let source = result
            .units
            .iter()
            .filter_map(|k| e.catalog.expression(k))
            .collect::<Vec<_>>();
        let dimension = e.catalog.dimension(&source[0]).unwrap();
        let mut edited = e.settings("", &r).0;
        let mut found = 0;
        for key in &used {
            let Some(unit) = e.catalog.expression(key) else {
                continue;
            };
            if !source.contains(&unit)
                && e.catalog.dimension(&unit).as_ref() == Some(&dimension)
                && e.after_number(key, &mut edited).is_some()
            {
                found += 1;
            }
        }
        assert!(found > 0, "{q}");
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

fn check_buttons(batch: &[String]) -> (usize, BTreeSet<String>, Vec<String>) {
    let (e, mut r) = fixture();
    let mut offered = 0;
    let mut used = BTreeSet::new();
    let mut failures = vec![];
    // Every button meets every word and unit that it can follow.
    let mut met = Met::default();
    for q in batch {
        if !met.is_new([without_numbers(q)]) {
            continue;
        }
        r.favourites = Scores::default();
        let before = e.answer(q, &r);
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
        // A button row omits units already written and has a fixed capacity.
        // Exercise every answer as an edit, even when it did not fit the row.
        let mut edited = e.settings(q, &r).0;
        let tree = e.parser.parse(&edited).unwrap().tree;
        let mut seen = BTreeSet::new();
        for expected in &before.answers {
            if tree.target.is_some() {
                break;
            }
            let Some(key) = stored_key(expected).filter(|k| seen.insert(k.clone())) else {
                continue;
            };
            let Some(unit) = e.catalog.expression(&key) else {
                continue;
            };
            let Some(button) = e.after_amount(&key, &unit, &tree.value, q, &mut edited) else {
                continue;
            };
            let words = without_numbers(q);
            if !met.is_due(&button.text, words.split(' ').map(str::to_owned)) {
                continue;
            }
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
        if e.answer(q, &r).parsed.map(|l| l.text) != before.parsed.map(|l| l.text) {
            failures.push(q.clone())
        }
    }
    (offered, used, failures)
}

#[test]
fn compound_targets_preserve_angle_and_duration_preferences() {
    let (e, mut r) = fixture();
    prefer(
        &mut r,
        [("arcsecond".to_owned(), 6), ("arcminute".to_owned(), 4)],
    );
    let result = e.answer("34.12345 to deg+m+s", &r);
    assert_eq!(
        result.parsed.unwrap().text,
        "34.12345 radians → degrees + arcminutes + arcseconds"
    );
    prefer(&mut r, [("month-average".to_owned(), 20)]);
    let result = e.answer("20 usd/month in usd/3 months", &r);
    let line = result.parsed.unwrap().text;
    assert_eq!(
        line,
        "20 USD/(365.2425/12 days) → USD/3 months (365.2425/12 days)"
    );
    let again = e.answer(&line, &r);
    assert_eq!(again.answers[0].number, result.answers[0].number);
}

#[test]
fn ranking_a_compound_leaves_its_parts_and_duration_abbreviations_alone() {
    let (e, mut r) = fixture();
    r.count = 1;
    prefer(&mut r, [("pound-force/inch^2".into(), 9)]);
    assert_eq!(e.answer("5 pounds", &r).parsed.unwrap().text, "5 pounds");
    prefer(&mut r, [("week".into(), 9), ("minute".into(), 9)]);
    for (text, line) in [
        ("10 w * 3 h", "10 watts × 3 hours"),
        ("10w", "10 watts"),
        ("10 m", "10 meters"),
        ("1w2d", "1 week + 2 days"),
        ("13m20s", "13 minutes + 20 seconds"),
    ] {
        assert_eq!(e.answer(text, &r).parsed.unwrap().text, line, "{text}");
    }
}

#[test]
fn named_quotients_do_not_invert_the_unit_on_retyping() {
    let (e, r) = fixture();
    for text in ["365/12 days", "365.25/12 days", "365.2425/12 days"] {
        let line = e.answer(text, &r).parsed.unwrap();
        assert_eq!(line.text, text);
        let converted = e.answer(&format!("{text} in hours"), &r);
        assert_eq!(converted.answers[0].unit, "h");
    }
}

struct StopAfter {
    polls: std::sync::atomic::AtomicUsize,
    limit: usize,
}

impl StopAfter {
    fn new(limit: usize) -> std::sync::Arc<Self> {
        std::sync::Arc::new(Self {
            polls: Default::default(),
            limit,
        })
    }

    fn polls(&self) -> usize {
        self.polls.load(std::sync::atomic::Ordering::Relaxed)
    }
}

impl unitcast_parser::Cancellation for StopAfter {
    fn cancelled(&self) -> bool {
        self.polls
            .fetch_add(1, std::sync::atomic::Ordering::Relaxed)
            >= self.limit
    }
}

#[test]
fn ambiguous_chains_poll_for_cancellation_during_search_and_display() {
    let (_, mut r) = fixture();
    r.count = 1;
    let e = Engine::new(
        ["en", "de", "es", "ar", "ko", "ja"]
            .map(String::from)
            .into(),
        "en",
    )
    .unwrap();
    for n in [8, 32, 96] {
        for (part, join) in [
            ("2m", "+"),
            ("2T", "/"),
            ("(2m/3b)", "/"),
            ("1w2d", "+"),
            ("(2m + 1)", "+"),
        ] {
            let text = std::iter::repeat_n(part, n).collect::<Vec<_>>().join(join);
            let counter = StopAfter::new(usize::MAX);
            r.cancelled = Some(counter.clone());
            let response = e.answer(&text, &r);
            let polls = counter.polls();
            assert!(polls >= n);
            // Stop after at least one pass has begun. A partial answer must
            // never escape, even if the first reading already succeeded.
            let stop = StopAfter::new(polls / 2);
            r.cancelled = Some(stop);
            let cancelled = e.answer(&text, &r);
            assert_eq!(cancelled.error.unwrap().reason, Reason::TooComplex);
            assert!(cancelled.answers.is_empty());
            assert_ne!(
                response.error.as_ref().map(|e| e.reason),
                Some(Reason::Internal)
            );
            if part == "2m" {
                assert!(!response.answers.is_empty(), "{n} {part}");
            }
        }
    }
}

#[test]
fn cancellation_discards_answers_menus_and_buttons_at_every_poll() {
    let (e, mut r) = fixture();
    for text in ["2m", "sqrt(4m)", "2m in ft", "2m + 10", "5 lb + 5"] {
        r.cancelled = None;
        let expected = e.answer(text, &r);
        let counter = StopAfter::new(usize::MAX);
        r.cancelled = Some(counter.clone());
        e.answer(text, &r);
        for limit in 0..counter.polls() {
            let stop = StopAfter::new(limit);
            r.cancelled = Some(stop.clone());
            let response = e.answer(text, &r);
            assert_eq!(
                response.error.map(|e| e.reason),
                Some(Reason::TooComplex),
                "{text} {limit}"
            );
            assert!(response.parsed.is_none() && response.answers.is_empty());
            assert!(response.menus.is_empty() && response.buttons.is_empty());
            assert!(
                stop.polls() <= limit + 32,
                "{text} {limit}: {}",
                stop.polls()
            );
        }
        r.cancelled = None;
        let fresh = e.answer(text, &r);
        assert_eq!(
            fresh.answers.first().map(|a| &a.text),
            expected.answers.first().map(|a| &a.text)
        );
    }
}
