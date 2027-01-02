#![forbid(unsafe_code)]
#![allow(
    clippy::unwrap_used,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects
)]
use serde_json::Value;
use std::collections::{BTreeSet, HashSet};
use unitcast::{Answer, Kind, Reason, Request};
use unitcast_catalog::{Catalog, Language, key};
use unitcast_evaluator::{Evaluation, Evaluator, factors};
use unitcast_parser::{Expr, Node, ParseError, Parsed, Parser, Query, Reading, Target, UnitFactor};
#[path = "support/engines.rs"]
pub mod engines;
#[path = "support/language_rows.rs"]
mod localized;
mod support;

struct World {
    c: Catalog,
    p: Parser,
    shown: Language,
    r: Request,
}
impl World {
    fn new(active: &[&str]) -> Self {
        let c = Catalog::load().unwrap();
        let shown = c.language("en").unwrap();
        let data = c
            .parser_data(
                &active.iter().map(|s| s.to_string()).collect::<Vec<_>>(),
                "en",
            )
            .unwrap();
        let p = Parser::new(data, unitcast_rules::rules()).unwrap();
        Self {
            c,
            p,
            shown,
            r: support::request("en"),
        }
    }
    fn parse(&self, text: &str) -> Result<Parsed, ParseError> {
        self.p.parse(&self.query(text))
    }
    fn query(&self, text: &str) -> Query {
        Query {
            cancelled: None,
            text: text.into(),
            now: self.r.now,
            zone: self.r.zone.clone(),
            locale: self.r.locale.clone(),
            zones: self.r.zones.clone(),
            choices: vec![],
            seen: vec![],
            languages: Default::default(),
            preferred: Default::default(),
            local: Default::default(),
        }
    }
    fn eval(&self) -> Evaluator<'_> {
        Evaluator::new(
            &self.c,
            &self.r.rates.values,
            self.p.data.zones.name_of(&self.r.zone),
            self.r.zones.as_ref(),
        )
    }
    fn print(&self, n: &Node, hour24: bool) -> String {
        let mut locale = self.r.locale.clone();
        locale.hour24 = hour24;
        self.p.print(n, &locale, &self.shown).text
    }
}

fn rows() -> impl Iterator<Item = Value> {
    include_str!("../../data/corpus/corpus.jsonl")
        .lines()
        .filter(|l| !l.is_empty())
        .map(|l| serde_json::from_str(l).unwrap())
}

fn readings(p: &Parsed) -> String {
    p.ambiguous_words
        .iter()
        .map(|w| {
            w.options
                .iter()
                .map(|r| match r {
                    Reading::Zone(s) | Reading::Word(s) => s.clone(),
                    Reading::Unit(u) => u
                        .factors
                        .iter()
                        .map(|(id, power)| {
                            if *power == 1 {
                                id.clone()
                            } else {
                                format!("{id}^{power}")
                            }
                        })
                        .collect::<Vec<_>>()
                        .join("*"),
                })
                .collect::<Vec<_>>()
                .join(", ")
        })
        .collect::<Vec<_>>()
        .join("; ")
}

/// The name after the last arrow has to fit the answer. A new kind of target needs a line here.
fn describes(target: &Target, name: &str, result: &Evaluation, answer: &Answer) -> bool {
    let units = |u: &[UnitFactor]| key(&factors(u));
    match target {
        Target::Unit(u) => answer.units.contains(&units(u)),
        Target::Units(list) => {
            let asked = list.iter().map(|u| units(u)).collect::<BTreeSet<_>>();
            let sets = |key: &String| key.contains('+');
            answer.units.iter().all(|u| sets(u) || asked.contains(u))
        }
        Target::Date => matches!(result, Evaluation::Date(_)) && answer.kind == Kind::Date,
        Target::Time => matches!(result, Evaluation::Time(_)) && answer.kind == Kind::Time,
        Target::Percent => answer.kind == Kind::Percent && answer.text.ends_with(name),
        Target::NumberBase(radix) => {
            name.ends_with(&radix.to_string())
                && answer.kind == Kind::Digits
                && answer
                    .text
                    .chars()
                    .all(|c| "−.,…".contains(c) || c.is_digit(*radix))
        }
        Target::Rational(_) => answer
            .text
            .trim_start_matches('−')
            .split('/')
            .all(|part| part.parse::<u64>().is_ok()),
        Target::Roman(_) => answer.text.chars().all(|c| "IVXLCDM".contains(c)),
        Target::Timestamp => answer.kind == Kind::Unix,
    }
}

#[test]
fn what_stands_after_the_last_arrow_describes_the_first_answer() {
    let world = World::new(&["en"]);
    let engine = support::engine(&["en"], "en");
    let eval = world.eval();
    let mut kinds = HashSet::new();
    let mut failures = vec![];
    let searches = include_str!("../../data/corpus/parity.txt")
        .lines()
        .filter_map(|line| line.split(" | ").nth(1).map(str::to_owned));
    let corpus = rows().map(|row| row["query"].as_str().unwrap().to_owned());
    for q in corpus
        .chain(searches)
        .chain(["now in time".into(), "now in date".into()])
    {
        let response = engine.answer(&q, &world.r);
        let (Some(line), Some(first)) = (response.parsed, response.answers.first()) else {
            continue;
        };
        let tree = world.parse(&q).unwrap().tree;
        let Expr::Convert(_, target, _) = &tree.kind else {
            continue;
        };
        let (_, name) = line.text.rsplit_once(" → ").unwrap();
        kinds.insert(std::mem::discriminant(target));
        if !describes(target, name, &eval.evaluate(&tree).unwrap(), first) {
            failures.push(format!("{q}: {} gave {}", line.text, first.text));
        }
    }
    assert!(failures.is_empty(), "{failures:#?}");
    assert_eq!(kinds.len(), 9, "the corpus has every kind of target");
}

#[test]
fn corpus_meanings_readings_and_printed_trees() {
    let world = World::new(&["en"]);
    let eval = world.eval();
    let mut failures = vec![];
    let (mut printed, mut stated, mut deferred) = (0, 0, 0);
    for row in rows() {
        let q = row["query"].as_str().unwrap();
        let expected = row["error"].as_str();
        let parsed = world.parse(q);
        let reason = parsed.as_ref().err().map(|e| Reason::from(e.reason).code());
        if row["id"] == "82-25" {
            assert_eq!(reason, Some("syntax"));
            continue;
        }
        if matches!(expected, Some("undefined" | "out_of_domain" | "too_large")) {
            deferred += 1;
        } else if expected != reason {
            failures.push(format!("{q}: {reason:?} vs {expected:?}"));
            continue;
        }
        let Ok(p) = parsed else {
            assert!(expected.is_some());
            continue;
        };
        if let Some(order) = row["readings"].as_str() {
            stated += 1;
            if readings(&p) != order {
                failures.push(format!("{q}: {} vs {order}", readings(&p)))
            }
        }
        let shown = eval.with_lengths(&p.tree);
        let same = |text: &str| {
            world
                .parse(text)
                .is_ok_and(|a| eval.with_lengths(&a.tree).same_meaning(&shown))
        };
        if let Some(text) = row["parsed"].as_str()
            && !same(text)
        {
            failures.push(format!("{q}: expected {text}"))
        }
        for clock in [false, true] {
            let line = world.print(&shown, clock);
            if !same(&line)
                || !world
                    .parse(&line)
                    .is_ok_and(|p| world.print(&eval.with_lengths(&p.tree), clock) == line)
            {
                failures.push(format!("{q}: printed {line}"))
            }
        }
        printed += 1;
    }
    assert!(
        failures.is_empty(),
        "{} failures {:#?}",
        failures.len(),
        failures.iter().take(18).collect::<Vec<_>>()
    );
    assert!(stated >= 29);
    assert_eq!((printed, deferred), (3264, 51));
}

#[path = "support/stream.rs"]
mod stream;
use stream::Stream;
fn words(s: &str) -> Vec<&str> {
    let mut out = vec![];
    let mut iter = s.char_indices().peekable();
    let digit = |c: char| c.is_ascii_digit() || ".,:".contains(c);
    while let Some((start, c)) = iter.next() {
        if c.is_ascii_whitespace() {
            continue;
        }
        while iter
            .peek()
            .is_some_and(|(_, n)| digit(c) && digit(*n) || c.is_alphabetic() && n.is_alphabetic())
        {
            iter.next();
        }
        let end = iter.peek().map_or(s.len(), |(i, _)| *i);
        out.push(&s[start..end]);
    }
    out
}

#[test]
fn random_words_print_without_changing_meaning() {
    let app = support::engine(&["en"], "en");
    let w = World::new(&["en"]);
    let eval = w.eval();
    let data = rows().collect::<Vec<_>>();
    let rows = data
        .iter()
        .map(|row| row["query"].as_str().unwrap())
        .collect::<Vec<_>>();
    let tokens = rows.iter().flat_map(|s| words(s)).collect::<Vec<_>>();
    let mut stream = Stream::new();
    let mut valid = 0;
    for _ in 0..20_000 {
        let q = match stream.next(3) {
            0 => (0..1 + stream.next(9))
                .map(|_| stream.pick(&tokens))
                .collect::<Vec<_>>()
                .join(" "),
            1 => {
                let mut parts = stream.pick(&rows).split(' ').collect::<Vec<_>>();
                let i = stream.next(parts.len());
                parts[i] = stream.pick(&tokens);
                parts.join(" ")
            }
            _ => [
                stream.pick(&rows),
                stream.pick(&[" ", " + ", " in ", " * ", " per ", " / ", " of "]),
                stream.pick(&rows),
            ]
            .concat(),
        };
        if let Ok(p) = w.parse(&q) {
            let shown = eval.with_lengths(&p.tree);
            let line = w.print(&shown, false);
            let means = |text: &str| {
                w.parse(text)
                    .is_ok_and(|t| eval.with_lengths(&t.tree).same_meaning(&shown))
            };
            // The app can replace a full name that denotes something
            // else in this expression by an unambiguous spelling.
            assert!(
                means(&line) || app.answer(&q, &w.r).parsed.is_some_and(|p| means(&p.text)),
                "{q} -> {line}"
            );
            valid += 1;
        }
    }
    assert!(valid > 400);
}
#[test]
fn random_formulas_preserve_the_quantity_or_moment() {
    let w = World::new(&["en"]);
    let eval = w.eval();
    let mut stream = Stream::new();
    let terms = [
        "today",
        "now",
        "Jan 31",
        "1 month",
        "0.5 month",
        "1/52 year",
        "2/7 months",
        "3 days",
        "1.5 years",
        "1 decade",
        "2 h",
        "2",
        "1/3",
        "20 eur",
        "5 usd/mo",
        "usd/year",
        "asin(1)",
        "(1 month + 3 days)",
        "(1 usd + 2 eur)/mo",
    ];
    let mut valid = 0;
    for _ in 0..20_000 {
        let mut q = String::new();
        for _ in 0..2 + stream.next(4) {
            q.push_str(stream.pick(&terms));
            q.push_str(stream.pick(&[
                " + ", " - ", " * ", " / ", " in ", " over ", " per ", " for ",
            ]));
        }
        q.push_str(stream.pick(&terms));
        let Ok(p) = w.parse(&q) else { continue };
        let Ok(value) = eval.evaluate(&p.tree) else {
            continue;
        };
        let line = w.print(&eval.with_lengths(&p.tree), false);
        let again = w
            .parse(&line)
            .ok()
            .and_then(|p| eval.evaluate(&p.tree).ok());
        let ok = match (value, again) {
            (Evaluation::Date(a), Some(Evaluation::Date(b))) => a == b,
            (Evaluation::Time(a), Some(Evaluation::Time(b))) => a == b,
            (Evaluation::PointInTime(a), Some(Evaluation::PointInTime(b))) => a.at == b.at,
            (Evaluation::Amount(a), Some(Evaluation::Amount(b))) => {
                a.dimension == b.dimension && a.value == b.value
            }
            _ => false,
        };
        assert!(ok, "{q} -> {line}");
        valid += 1;
    }
    assert!(valid > 400);
}

fn repeated(term: &str, times: usize, separator: &str) -> String {
    vec![term; times].join(separator)
}

#[test]
fn parse_and_print_at_the_limits() {
    use unitcast_parser::Reason::*;
    let w = World::new(&["en", "ko", "de"]);
    let long_sum = repeated("8 oz", 100, " + ");
    let long_list = format!("max({})", repeated("8 oz", 100, ", "));
    let mut cases = vec![
        (format!("{long_sum} in cups"), None),
        (long_sum, None),
        (repeated("8 oz", 100, " * "), None),
        (repeated("8 oz", 100, " / "), None),
        (format!("{long_list} in cups"), None),
        (long_list, None),
        ("8 oz / 3 oz * ".repeat(40) + "2", None),
        (format!("5{} 5", " in".repeat(120)), Some(MissingOperator)),
        (repeated("in", 120, " "), None),
        (format!("5 {}", repeated("oz", 120, "/")), Some(TooComplex)),
        (format!("5 {}", repeated("oz", 15, "/")), None),
        (format!("{}8 oz{}", "(".repeat(30), ")".repeat(30)), None),
        ("(".repeat(400), Some(TooComplex)),
        (
            format!("{}5{}", "(".repeat(40), ")".repeat(40)),
            Some(TooComplex),
        ),
        (format!("5 km/{}", "(".repeat(400)), Some(TooComplex)),
        ("10% of ".repeat(30) + "5", None),
        ("80".to_owned() + &" - 10%".repeat(8), None),
        ("80".to_owned() + &" - 10%".repeat(40), Some(TooComplex)),
        ("10% off ".repeat(8) + "80", None),
        ("10% off ".repeat(50) + "80", Some(TooComplex)),
        (repeated("1", 500, "+"), None),
        (repeated("1", 501, "+"), Some(TooComplex)),
        ("9:00".to_owned() + &" + 1 min".repeat(300), None),
        (repeated("7", 100, " x ") + " km", None),
        ("1".to_owned() + &"!".repeat(500), None),
        ("1".to_owned() + &"!²".repeat(260), Some(TooComplex)),
        (
            "(".repeat(15) + "1" + &("!²".repeat(25) + ")").repeat(15),
            Some(TooComplex),
        ),
        ("a".repeat(20001), Some(TooComplex)),
        ("q".repeat(20000), Some(UnknownWord)),
        ("9".repeat(19000), None),
        ("5 km * 1e99999".into(), None),
        (repeated("1e99999", 300, " * ") + " km", None),
        ("1e100001".into(), Some(InvalidNumber)),
        ("1e99999999999".into(), Some(InvalidNumber)),
        ("5 km^99999999999".into(), Some(InvalidNumber)),
        (
            format!("(5 km)^({})", repeated("1e99999", 300, " * ")),
            Some(IncompatibleUnits),
        ),
    ];
    for (term, n) in [
        ("- ", 400),
        ("2^", 400),
        ("2^-", 300),
        ("abs(", 200),
        ("between ", 400),
        ("10% of ", 200),
    ] {
        cases.push((term.repeat(n) + "5", Some(TooComplex)));
    }
    let errors = std::thread::Builder::new()
        .stack_size(512 * 1024)
        .spawn(move || {
            let mut errors = vec![];
            for (i, (query, expected)) in cases.into_iter().enumerate() {
                eprintln!("limit {i} {:?}", query.chars().take(24).collect::<String>());
                let actual = w
                    .parse(&query)
                    .map(|p| w.print(&p.tree, false))
                    .err()
                    .map(|e| e.reason);
                if expected != actual {
                    errors.push((i, expected, actual))
                }
            }
            errors
        })
        .unwrap()
        .join()
        .unwrap();
    assert!(errors.is_empty(), "{errors:?}");
}

#[path = "support/batches.rs"]
mod batches;

#[path = "support/growth.rs"]
mod growth;

#[path = "support/readings.rs"]
mod alternatives;

#[test]
fn api_limits_are_reported_in_utf16() {
    let engine = support::engine(&["en"], "en");
    let r = support::request("en");
    let text = "🪐".repeat(10_001);
    let error = engine.answer(&text, &r).error.unwrap();
    assert_eq!(error.reason, Reason::TooComplex);
    assert_eq!(error.span.end, 20_002);
}

#[test]
fn repeated_targets_retain_the_explicit_conversions() {
    let w = World::new(&["en", "ko", "de"]);
    let tree = w.parse(&repeated("in", 120, " ")).unwrap().tree;
    let line = w.p.print(&tree, &w.r.locale, &w.shown);
    assert_eq!(line.text, "1 inch".to_owned() + &" → inches".repeat(59));
    assert_eq!(line.segments[2].source, unitcast::Span { start: 6, end: 8 });
    assert_eq!(
        line.segments.last().unwrap().source,
        unitcast::Span {
            start: 354,
            end: 359
        }
    );
}

#[path = "support/brackets.rs"]
mod brackets;
