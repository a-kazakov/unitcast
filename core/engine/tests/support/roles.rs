#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

//! Compare natural-language calculations to their symbolic forms, with
//! special attention to words that can either divide units or convert.

use crate::{Engine, Rates, Request, language_codes, locale_of, render::Render, session::written};
use std::collections::BTreeSet;
use std::sync::Arc;
#[path = "cover.rs"]
pub mod cover;
#[path = "pool.rs"]
pub mod pool;
use unitcast_catalog::Language;
use unitcast_evaluator::{Evaluator, factors};
use unitcast_number::integer;
use unitcast_parser::{Expr, Node, PrintedWords, RoleWord, Target, UnitPlace};

const TIME: &[&str] = &["hour", "minute", "day"];
const LENGTH: &[&str] = &["kilometer", "meter"];
const MONEY: &[&str] = &["USD", "EUR"];
const MASS: &[&str] = &["kilogram", "gram"];
const ENERGY: &[&str] = &["kilocalorie", "kilojoule"];
const RATES: &[(&[&str], &[&str])] = &[
    (LENGTH, TIME),
    (MONEY, TIME),
    (TIME, LENGTH),
    (ENERGY, MASS),
    (MONEY, MASS),
    (&["liter"], TIME),
    (MONEY, ENERGY),
];

#[derive(Clone)]
struct Pair {
    // Keep all spellings of one expression together.
    signs: String,
    words: String,
    /// Its parts: each word and unit with its position.
    parts: Vec<String>,
}
impl Pair {
    fn new(words: String, signs: String) -> Self {
        let parts = vec![];
        Self {
            words,
            signs,
            parts,
        }
    }
    fn of<const N: usize>(mut self, parts: [(&str, &str); N]) -> Self {
        let parts = parts.map(|(place, part)| format!("{place} {part}"));
        self.parts.extend(parts);
        self
    }
    fn with_parts(mut self, other: &Self) -> Self {
        self.parts.extend_from_slice(&other.parts);
        self
    }
    fn then(&self, rhs: &Self) -> Self {
        let words = format!("{} {}", self.words, rhs.words);
        let signs = format!("{} {}", self.signs, rhs.signs);
        Self::new(words, signs).with_parts(self).with_parts(rhs)
    }
    /// A rate directly followed by a conversion.
    fn converted(&self, target: &Self) -> Self {
        let mut pair = self.then(target);
        let rates = self.parts.iter().filter(|part| part.starts_with(RATE));
        pair.parts
            .extend(rates.map(|rate| format!("{rate} converted")));
        pair
    }
    fn product(&self, left: &str, word: &str) -> Self {
        let words = format!("{left} {}", join(word, &self.words));
        let signs = format!("{left} * {}", self.signs);
        Self::new(words.trim().into(), signs.trim().into()).with_parts(self)
    }
    fn texts(&self) -> (&str, &str) {
        (&self.signs, &self.words)
    }
}
// Equal texts are the same query, regardless of how they were built.
impl PartialEq for Pair {
    fn eq(&self, other: &Self) -> bool {
        self.texts() == other.texts()
    }
}
impl Eq for Pair {}
impl PartialOrd for Pair {
    fn partial_cmp(&self, other: &Self) -> Option<std::cmp::Ordering> {
        Some(self.cmp(other))
    }
}
impl Ord for Pair {
    fn cmp(&self, other: &Self) -> std::cmp::Ordering {
        self.texts().cmp(&other.texts())
    }
}

fn join(word: &str, next: &str) -> String {
    if word.ends_with(['_', '\'']) {
        format!("{}{next}", word.trim_end_matches('_'))
    } else {
        format!("{word} {next}")
    }
}

fn phrases<'a>(all: &'a [RoleWord], roles: &[&str]) -> Vec<&'a str> {
    let mut seen = BTreeSet::new();
    all.iter()
        .filter(|w| roles.contains(&w.role.as_str()) && seen.insert(&w.phrase))
        .map(|w| w.phrase.as_str())
        .collect()
}

struct Templates<'a> {
    names: &'a Language,
    units: &'a BTreeSet<&'a str>,
    per: &'a str,
    into: &'a str,
    over: Vec<&'a str>,
    lasting: Vec<&'a str>,
    at: Vec<&'a str>,
}

impl Templates<'_> {
    fn amount(&self, n: i64, id: &str) -> String {
        format!(
            "{n} {}",
            self.names.name_of(id, UnitPlace::After(Some(&integer(n))))
        )
    }
    fn each(&self, id: &str) -> String {
        self.names.name_of(id, UnitPlace::Each)
    }
    fn alone(&self, id: &str) -> String {
        self.names.name_of(id, UnitPlace::Alone)
    }
    fn rate(&self, a: &str, b: &str) -> Pair {
        let quantity = self.amount(12, a);
        let below = self.each(b);
        Pair::new(
            format!("{quantity} {}", join(self.per, &below)),
            format!("{quantity}/{below}"),
        )
        .of([("per", self.per), ("above", a), ("below", b)])
        .of([(RATE, &format!("{} {a} {b}", self.per))])
    }
    fn conversion(&self, id: &str, below: Option<&str>) -> Pair {
        let name = self.alone(id);
        let mut pair = Pair::new(join(self.into, &name), format!("→ {name}")).of([
            ("per", self.per),
            ("into", self.into),
            ("to", id),
        ]);
        if let Some(b) = below {
            let below = self.each(b);
            pair.words.push(' ');
            pair.words.push_str(&join(self.per, &below));
            pair.signs.push('/');
            pair.signs.push_str(&below);
            return pair.of([("to below", b)]);
        }
        pair
    }
    fn targets(&self, above: &[&str], below: &[&str]) -> Vec<Pair> {
        let mut terms = vec![];
        for &a in above {
            terms.push(self.conversion(a, None));
            for &b in below {
                if b != a {
                    terms.push(self.conversion(a, Some(b)))
                }
            }
        }
        terms
    }
    fn speed(&self, unit: &str, conversion: &Pair) -> bool {
        self.per == self.into
            && LENGTH.contains(&unit)
            && TIME.iter().any(|id| {
                let each = self.each(id);
                each == self.alone(id) && conversion.words.starts_with(&join(self.per, &each))
            })
    }
    fn products(&self, rate: &Pair, unit: &str) -> Vec<Pair> {
        let amount = self.amount(5, unit);
        self.over
            .iter()
            .map(|word| {
                let factor = Pair::new(join(word, &amount), format!("* {amount}"));
                rate.then(&factor.of([("over", word), ("times", unit)]))
            })
            .chain(self.at.iter().map(|word| {
                let product = rate.product(&amount, word);
                product.of([("at", word), ("times", unit)])
            }))
            .collect()
    }
    fn rates(&self, above: &[&str], below: &[&str], out: &mut BTreeSet<Pair>) {
        let mut targets = self.targets(above, below);
        for &a in above {
            for &b in below {
                let word = format!("{} {}", self.alone(b), join(self.per, &self.each(a)));
                if !self.units.contains(word.as_str()) {
                    targets.push(self.conversion(b, Some(a)));
                }
            }
        }
        for &a in above {
            let others = above
                .iter()
                .copied()
                .filter(|&id| id != a)
                .collect::<Vec<_>>();
            let terms = if TIME.contains(&a) {
                self.targets(&others, below)
            } else {
                targets.clone()
            };
            let same = self.conversion(a, None);
            for &b in below {
                let rate = self.rate(a, b);
                out.insert(rate.clone());
                out.extend(targets.iter().map(|t| rate.converted(t)));
                for m in below {
                    for product in self.products(&rate, m) {
                        out.extend(
                            others
                                .iter()
                                .map(|id| self.conversion(id, None))
                                .filter(|t| !below.iter().any(|u| self.speed(u, t)))
                                .map(|t| product.then(&t)),
                        );
                        out.insert(product);
                    }
                }
                for word in &self.lasting {
                    let wage = rate.product(&self.amount(5, b), word);
                    let wage = wage.of([("lasting", word)]);
                    if TIME.contains(&b) || MONEY.contains(&a) {
                        out.extend(
                            others
                                .iter()
                                .map(|id| wage.then(&self.conversion(id, None))),
                        );
                    }
                    out.insert(wage);
                }
                for word in self.over.iter().chain(&self.lasting) {
                    let count = self.amount(12, a);
                    let size = self.amount(5, b);
                    let quotient = Pair::new(
                        format!("{count} {}", join(word, &size)),
                        format!("{count} / ({size})"),
                    )
                    .of([
                        ("per", self.per),
                        ("of", a),
                        ("quotient", word),
                        ("size", b),
                    ]);
                    out.extend(
                        terms
                            .iter()
                            .filter(|t| **t != same && !self.speed(b, t))
                            .map(|t| quotient.then(t)),
                    );
                }
            }
        }
    }

    fn shares_and_inverses(&self, out: &mut BTreeSet<Pair>) {
        for &a in TIME {
            for &b in TIME {
                if a == b {
                    continue;
                }
                let rate = self.rate(a, b);
                out.extend(self.targets(TIME, TIME).iter().map(|t| rate.converted(t)));
                for product in self.products(&rate, b) {
                    out.extend(
                        TIME.iter()
                            .filter(|id| **id != a)
                            .map(|id| product.then(&self.conversion(id, None))),
                    );
                    out.insert(product);
                }
                for word in &self.at {
                    out.extend(
                        MONEY
                            .iter()
                            .map(|id| rate.then(&self.rate(id, a).product("", word)))
                            .map(|p| p.of([("price at", word)])),
                    );
                }
            }
        }
        for unit in ["second", "millisecond"] {
            for (from, to) in [(unit, "hertz"), ("hertz", unit)] {
                let amount = self.amount(12, from);
                let amount = Pair::new(amount.clone(), amount).of([("inverse", from)]);
                out.insert(amount.then(&self.conversion(to, None)));
            }
        }
    }
}

fn examples(engine: &Engine) -> BTreeSet<Pair> {
    let data = &engine.parser.data;
    let units = data
        .spellings
        .iter()
        .map(|s| s.text.as_str())
        .collect::<BTreeSet<_>>();
    let roles = &data.languages[0].roles;
    let per_words = phrases(roles, &["per"]);
    let conversions = phrases(roles, &["in", "to"]);
    let basic = conversions
        .iter()
        .find(|w| !per_words.contains(w))
        .copied()
        .unwrap_or(conversions[0]);
    let mut out = BTreeSet::new();
    for per in per_words {
        let both = conversions.contains(&per);
        let into = if both { per } else { basic };
        let n = if both { usize::MAX } else { 1 };
        let mut other = phrases(roles, &["per", "and"]);
        // When the divisor already doubles as a conversion, keep the
        // multiplier unambiguous. Any form of "in" before a number can
        // itself divide the amounts instead of applying the rate.
        if both {
            other.extend(phrases(roles, &["in"]));
        }
        let templates = Templates {
            names: &engine.shown,
            units: &units,
            per,
            into,
            over: phrases(roles, &["for", "over"])
                .into_iter()
                .filter(|&w| w != per && w != into)
                .take(n)
                .collect(),
            lasting: phrases(roles, &["for"])
                .into_iter()
                .filter(|&w| w != into)
                .take(n)
                .collect(),
            at: phrases(roles, &["at"])
                .into_iter()
                .filter(|&w| w != into && !other.contains(&w) && !units.contains(w))
                .take(n)
                .collect(),
        };
        for (above, below) in RATES.iter().take(if both { RATES.len() } else { 2 }) {
            templates.rates(above, below, &mut out);
        }
        if both {
            templates.shares_and_inverses(&mut out)
        }
    }
    out
}

// Amounts that differ only in source positions have identical evaluation,
// conversion, and display. Keep the exact operator tree and unit order,
// including counts and powers. Always parse both texts independently.
fn clear_positions(node: &mut Node) {
    node.span = Default::default();
    match &mut node.kind {
        Expr::Quantity(child, units)
        | Expr::PerUnit(child, units)
        | Expr::Convert(child, Target::Unit(units), _) => {
            for u in units {
                u.span = Default::default();
            }
            clear_positions(child)
        }
        Expr::Binary(_, left, right) => {
            clear_positions(left);
            clear_positions(right)
        }
        _ => {}
    }
}

fn request(code: &str) -> Request {
    let mut r = Request::new(
        locale_of(code).unwrap(),
        "2026-12-30T05:36:00Z".parse().unwrap(),
        "America/Los_Angeles",
        Rates::parse(include_str!("../../../data/corpus/rates-usd.json")).unwrap(),
    );
    r.count = 1;
    r
}

fn compare(e: &Engine, r: &Request, batch: &[Pair]) -> Vec<String> {
    let code = e.shown.code;
    let (mut q, mut prefs) = e.settings("", r);
    e.versions(&q, &mut prefs);
    let zone = e.parser.data.zones.name_of(&r.zone);
    let eval = Evaluator::new(&e.catalog, &r.rates.values, zone, r.zones.as_ref());
    let mut parse = |text: &String| {
        q.text.clone_from(text);
        e.parser.parse(&q).ok().map(|p| p.tree)
    };
    let answer = |tree: &Node, text: &str| {
        let value = eval.evaluate(tree).ok()?;
        let inputs = written(tree)
            .into_iter()
            .filter(|u| u.iter().all(|f| !f.open))
            .map(factors)
            .collect::<Vec<_>>();
        Render::new(e, r, tree, &inputs)
            .forms(&value, text, &eval, &prefs)?
            .into_iter()
            .next()
            .map(|a| a.text)
    };
    let mut failures = vec![];
    for group in batch.chunk_by(|a, b| a.signs == b.signs) {
        let signs = &group[0].signs;
        let mut reference = parse(signs);
        let expected = reference.as_ref().and_then(|tree| answer(tree, signs));
        if let Some(node) = &mut reference {
            clear_positions(node)
        }
        for pair in group {
            let mut tree = parse(&pair.words);
            if let Some(node) = &mut tree {
                clear_positions(node);
                if expected.is_some() && tree == reference {
                    continue;
                }
            }
            let actual = tree.as_ref().and_then(|tree| answer(tree, &pair.words));
            if expected.is_none() || actual != expected {
                failures.push(format!(
                    "{code} {} {actual:?} → {signs} {expected:?}",
                    pair.words
                ));
            }
        }
    }
    failures
}

/// Every pair of parts of one item, including each part with itself. A part includes its position:
/// the same unit in another place is
/// another part.
fn pairs<P: Ord + Clone>(parts: &[P]) -> Vec<(P, P)> {
    let mut parts = parts.to_vec();
    parts.sort();
    parts.dedup();
    let with = |(i, a): (usize, &P)| {
        let rest = parts.iter().skip(i);
        rest.map(|b| (a.clone(), b.clone())).collect::<Vec<_>>()
    };
    parts.iter().enumerate().flat_map(with).collect()
}

/// The names of word positions. All others are unit positions.
const WORDS: &[&str] = &[
    "per", "into", "over", "at", "lasting", "quotient", "price at",
];

/// The pairs of parts that matter in this language: a word with another word and with a unit. Two units do not depend
/// on the language, so they only need to be paired in some of them.
fn meetings(parts: &[String], turn: usize) -> Vec<(String, String)> {
    let is_word = |part: &str| {
        part.rsplit_once(' ')
            .is_some_and(|(place, _)| WORDS.contains(&place))
    };
    let mut pairs = pairs(parts);
    pairs.retain(|(a, b)| {
        let is_rate = a.starts_with(RATE) || b.starts_with(RATE);
        let letters = a.bytes().chain(b.bytes()).map(usize::from);
        let is_turn = letters.sum::<usize>() % SHARE == turn % SHARE;
        a == b || !is_rate && (is_word(a) || is_word(b) || is_turn)
    });
    pairs
}

/// A word between two units is read by what they measure, so the three count as one part. It stands alone and before a
/// conversion.
const RATE: &str = "rate";
const SHARE: usize = 15;

// Every word and unit is paired with every other one that it can occur with, in its
// place. Keep a symbolic calculation and all of its wordings together. A language
// with many phrases can use the whole pool.
fn batches(code: &str) -> impl Iterator<Item = (Arc<Engine>, Request, Vec<Pair>)> + use<> {
    let engine = Arc::new(Engine::new(vec![code.into()], code).unwrap());
    let r = request(code);
    let all = examples(&engine).into_iter().collect::<Vec<_>>();
    let turn = language_codes().position(|c| c == code).unwrap();
    let mut pairs = cover::cover(all, |p| meetings(&p.parts, turn))
        .into_iter()
        .peekable();
    std::iter::from_fn(move || {
        let mut batch = pairs.by_ref().take(256).collect::<Vec<_>>();
        batch.last()?;
        while pairs
            .peek()
            .is_some_and(|p| p.signs == batch.last().unwrap().signs)
        {
            batch.push(pairs.next().unwrap());
        }
        Some((Arc::clone(&engine), r.clone(), batch))
    })
}

#[test]
fn quotients_and_conversions_agree_with_signs() {
    let batches = language_codes().flat_map(batches);
    let results = pool::map(batches, 24, |(e, r, pairs)| {
        let problems = compare(&e, &r, &pairs);
        (e.shown.code, pairs.len(), problems)
    });
    let mut report = vec![];
    let mut total = 0usize;
    for language in results.chunk_by(|a, b| a.0 == b.0) {
        let code = language[0].0;
        let count: usize = language.iter().map(|row| row.1).sum();
        let errors: usize = language.iter().map(|row| row.2.len()).sum();
        if errors > 0 {
            total = total.saturating_add(errors);
            report.push(format!("{code} {errors} of {count}"));
            report.extend(
                language
                    .iter()
                    .flat_map(|row| row.2.iter())
                    .take(6)
                    .cloned(),
            );
        }
    }
    assert!(
        report.is_empty(),
        "{total} differences\n{}",
        report.join("\n")
    );
}

#[test]
fn constant_or_length() {
    // The French abbreviation for a foot also names a mathematical constant.
    let pairs = include_str!("../fixtures/pi.txt")
        .lines()
        .map(|s| Pair::new(s.replace('π', "pi"), s.into()))
        .collect::<Vec<_>>();
    let errors = compare(
        &Engine::new(vec!["fr".into()], "fr").unwrap(),
        &request("fr"),
        &pairs,
    );
    assert!(errors.is_empty(), "{}", errors.join("\n"));
}

#[test]
fn an_amount_for_each_person_is_a_total_or_an_error() {
    let totals = pool::map(language_codes(), 24, |code| {
        let mut answered = 0usize;
        let e = Engine::new(vec![code.into()], code).unwrap();
        let request = request(code);
        let roles = &e.parser.data.languages[0].roles;
        let person = e.shown.name_of("person", UnitPlace::Each);
        let people = e
            .shown
            .name_of("person", UnitPlace::After(Some(&integer(5))));
        let month = e.shown.name_of("month", UnitPlace::Each);
        let mut pairs = BTreeSet::new();
        for each in phrases(roles, &["each"]) {
            for between in phrases(roles, &["for"]) {
                for price in ["3 USD".to_string(), format!("3 USD/{month}")] {
                    let signs = format!("5 {people} * {price}/{person}");
                    for text in [
                        format!("{price} {each} {between} 5 {people}"),
                        format!("5 {people} {between} {price} {each}"),
                    ] {
                        pairs.insert(Pair::new(text, signs.clone()));
                    }
                }
            }
        }
        for pair in pairs {
            let actual = e.answer(&pair.words, &request);
            if let Some(a) = actual.answers.first() {
                let expected = e.answer(&pair.signs, &request);
                assert_eq!(
                    Some(&a.text),
                    expected.answers.first().map(|x| &x.text),
                    "{code} {} and {}",
                    pair.words,
                    pair.signs
                );
                answered = answered.saturating_add(1);
            }
        }
        answered
    });
    let answered = totals.iter().sum::<usize>();
    assert!(answered > 200, "only {answered} totals");
}

#[test]
fn percentage_questions() {
    let results = pool::map(language_codes(), 6, |code| {
        let e = Engine::new(vec![code.into()], code).unwrap();
        let r = request(code);
        let roles = &e.parser.data.languages[0].roles;
        let answer = |text: &str| {
            e.answer(text, &r)
                .answers
                .into_iter()
                .next()
                .map(|a| a.text)
        };
        let expected = answer("120 / 150 → %").unwrap();
        let mut queries = BTreeSet::from(["120 → % / 1.5".to_owned()]);
        for phrase in phrases(roles, &["share-of"]) {
            queries.insert(format!("120 {phrase} 150"));
        }
        for phrase in phrases(roles, &["share-after"]) {
            queries.insert(format!("150 {phrase} 120").replace(" _", ""));
        }
        // Some conversion words can be a number or a constant here.
        let into: Vec<_> = phrases(roles, &["in", "to", "into"])
            .into_iter()
            .filter(|p| answer(&format!("120 {}", p.trim_matches('_'))).is_none())
            .collect();
        let whole = phrases(roles, &["of"]);
        if let (Some(first), Some(of)) = (into.first(), whole.first()) {
            for name in phrases(roles, &["percent"]) {
                queries.insert(format!("120 {first} {name} {of} 150"));
            }
            for word in &into {
                queries.insert(format!("120 {word} % {of} 150"));
            }
            for word in &whole {
                queries.insert(format!("120 {first} % {word} 150"));
            }
        }
        let mut errors = Vec::new();
        let mut answered = 0usize;
        for query in queries
            .into_iter()
            .map(|q| q.replace("_ ", ""))
            .collect::<BTreeSet<_>>()
        {
            if let Some(value) = answer(&query) {
                answered = answered.saturating_add(1);
                if value != expected {
                    errors.push(format!("{code} {query}: {value} instead of {expected}"));
                }
            }
        }
        if answered == 0 {
            errors.push(format!("{code} had no successful percentage question"));
        }
        (answered, errors)
    });
    let count: usize = results.iter().map(|r| r.0).sum();
    let errors: Vec<_> = results.into_iter().flat_map(|r| r.1).collect();
    assert!(errors.is_empty(), "{}", errors.join("\n"));
    assert!(count > 500, "only {count} percentage answers");
}

#[test]
fn shared_side_connectors_admit_both_product_targets() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let language = &e.parser.data.languages[0];
        let mut operators = phrases(&language.roles, &["per"]);
        operators.extend(
            language
                .operators
                .iter()
                .filter(|w| w.operator == unitcast_parser::Operator::Multiply)
                .map(|w| w.phrase.as_str()),
        );
        let shared = phrases(&language.roles, &["by"]);
        let mut count = 0;
        for word in shared.into_iter().filter(|w| operators.contains(w)) {
            for (text, expected) in [
                (format!("3 {word} 2 kg → g"), "6,000 g"),
                (format!("3 {word} 2 kg → kg²"), "6 kg²"),
                (format!("2 {word} 30 min"), "60 min"),
                (format!("30 min {word} 2"), "60 min"),
                (format!("2 {word} 30 min + 15 min"), "75 min"),
                (format!("30 min {word} 2 + 15 min"), "75 min"),
            ] {
                let response = e.answer(&text, &r);
                assert_eq!(
                    response.answers.first().map(|a| a.text.as_str()),
                    Some(expected),
                    "{code} {text}"
                );
                count += 1;
            }
        }
        count
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

/// A word that joins sides and divides joins what has a square of its own.
/// Other measures of one dimension keep their ratio.
#[test]
fn words_for_sides_and_division_follow_the_square_of_the_unit() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let roles = &e.parser.data.languages[0].roles;
        let division = phrases(roles, &["per"]);
        let shared = phrases(roles, &["by"]);
        let mut count = 0;
        for word in shared.into_iter().filter(|w| division.contains(w)) {
            for (text, expected) in [
                (format!("3 m {word} 4 m"), "12 m²"),
                (format!("3 {word} 4 m"), "12 m²"),
                (format!("60 cm {word} 40 cm"), "2,400 cm²"),
                (format!("10 kg {word} 4 kg"), "2.5"),
                (format!("6 h {word} 4 h"), "1.5"),
                (format!("3 {word} 4 kg"), "12 kg"),
            ] {
                let response = e.answer(&text, &r);
                assert_eq!(
                    response.answers.first().map(|a| a.text.as_str()),
                    Some(expected),
                    "{code} {text}"
                );
                count += 1;
            }
        }
        count
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

/// A percentage is never a side, and taking a share precedes its quotient with
/// the amount. The operation is the same before a number and before a measure.
#[test]
fn a_share_before_a_shared_word_ignores_the_unit() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let roles = &e.parser.data.languages[0].roles;
        let words = phrases(roles, &["by"]);
        let divides = phrases(roles, &["for", "over", "at"]);
        let mut shares = phrases(roles, &["of", "percent-off", "by"]);
        // Endings are not separate words.
        shares.retain(|word| divides.contains(word) && !word.contains(['_', '-']));
        let answer = |text: &str| {
            let response = e.answer(text, &r);
            let first = response.answers.into_iter().next();
            first.map(|a| a.text).unwrap_or_default()
        };
        for word in &words {
            let share = answer(&format!("20% {word} 80"));
            assert!(!share.is_empty(), "{code} {word}");
            for unit in [".00 EUR", " km"] {
                let text = format!("20% {word} 80{unit}");
                assert_eq!(answer(&text), format!("{share}{unit}"), "{code} {text}");
            }
        }
        for word in &shares {
            for unit in ["", ".00 EUR"] {
                let text = format!("1/2 {word} 80{unit}");
                assert_eq!(answer(&text), format!("40{unit}"), "{code} {text}");
            }
        }
        words.len() + shares.len()
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

/// Equal amounts have the same relation to a fraction with an article.
/// Repeating its unit does not make it a rate.
#[test]
fn a_fraction_with_an_article_ignores_the_unit_of_its_partner() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let roles = &e.parser.data.languages[0].roles;
        let mut articles = phrases(roles, &["article"]);
        // Endings are not separate words.
        articles.retain(|word| !word.contains('_'));
        let connectors = phrases(roles, &["for"]);
        let answer = |text: &str| {
            let response = e.answer(text, &r);
            response.answers.into_iter().next().map(|a| a.text)
        };
        // Each article meets each connector once, in one of the two orders.
        for (i, article) in articles.iter().enumerate() {
            for (j, word) in connectors.iter().enumerate() {
                let query = |amount: &str| match (i + j) % 2 {
                    0 => format!("{amount} {word} 1/2 {article} h"),
                    _ => format!("1/2 {article} h {word} {amount}"),
                };
                let (same, other) = (query("2 h"), query("120 min"));
                assert_eq!(answer(&same), answer(&other), "{code} {same}");
            }
        }
        articles.len()
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

/// An article after a fraction measures the noun, so a price for it stays a
/// price per unit.
#[test]
fn a_measured_fraction_divides_a_price() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let roles = &e.parser.data.languages[0].roles;
        let articles = phrases(roles, &["article"]);
        let connectors = phrases(roles, &["for"]);
        for (i, article) in articles.iter().enumerate() {
            for (j, word) in connectors.iter().enumerate() {
                let half = ["1/2", "0.5"][(i + j) % 2];
                let text = format!("4 USD {word} {half} {article} kg");
                let response = e.answer(&text, &r);
                assert_eq!(
                    response.answers.first().map(|a| a.text.as_str()),
                    Some("8.00 USD/kg"),
                    "{code} {text}"
                );
            }
        }
        articles.len() * connectors.len()
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

#[test]
fn article_readings_use_the_complete_product_in_either_order() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let articles = phrases(&e.parser.data.languages[0].roles, &["article"]);
        for (i, word) in articles.iter().enumerate() {
            for (j, (left, right, expected)) in [
                (format!("0.5 {word} kg"), "15 mg/kg", "7.5 mg"),
                (format!("12.50 {word} h"), "8 h", "100"),
                (format!("12.50 {word} h"), "30 min", "6.25"),
            ]
            .into_iter()
            .enumerate()
            {
                let text = match (i + j) % 2 {
                    0 => format!("{left} * {right}"),
                    _ => format!("{right} * {left}"),
                };
                let response = e.answer(&text, &r);
                assert_eq!(
                    response.answers.first().map(|a| a.text.as_str()),
                    Some(expected),
                    "{code} {text}"
                );
            }
        }
        articles.len()
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

/// An article introduces a noun. Without one the word is the symbol that is
/// spelled like it, after every numeral and in every operation.
#[test]
fn a_symbol_spelled_like_an_article_measures_every_numeral() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let parsed = |text: &str| e.answer(text, &r).parsed.unwrap_or_default().text;
        let mut count = 0;
        for word in phrases(&e.parser.data.languages[0].roles, &["article"]) {
            // A phrase can have a symbol and a second word.
            if word.contains(' ') {
                continue;
            }
            let whole = parsed(&format!("2 {word}"));
            let Some(unit) = whole.strip_prefix("2 ") else {
                continue;
            };
            for text in [
                format!("2.5 {word}"),
                format!("3/2 {word}"),
                format!("0.5 {word} * 4"),
                format!("4 * 1.5 {word}"),
                format!("9 kg / 2.5 {word}"),
            ] {
                let reading = parsed(&text);
                assert!(reading.contains(unit), "{code} {text}: {reading}");
            }
            count += 1;
        }
        count
    });
    assert!(counts.into_iter().sum::<usize>() > 1);
}

/// A short form can be a unit and a multiple. The amount next to a
/// distributive word is a measure if it can be one.
#[test]
fn a_distributive_word_prefers_a_measure_to_a_multiple() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let data = &e.parser.data;
        let language = &data.languages[0];
        // Words with another relation can also mean that one. Endings are
        // not separate words.
        let only = |roles: &[&str]| {
            let mut words = phrases(&language.roles, roles);
            words.retain(|word| {
                let relation = |w: &&RoleWord| {
                    w.phrase == *word && !["article", "silent"].contains(&w.role.as_str())
                };
                let mut all = language.roles.iter().filter(relation);
                !word.starts_with('_')
                    && !language.operators.iter().any(|o| o.phrase == *word)
                    && all.all(|w| roles.contains(&w.role.as_str()))
            });
            words
        };
        let mut short = vec!["k"];
        short.extend(
            language
                .number_words
                .iter()
                .filter(|w| w.kind == unitcast_parser::NumberWordKind::Scale)
                .map(|w| w.text.as_str())
                .filter(|s| {
                    data.spellings
                        .iter()
                        .any(|u| u.text == *s && u.reading.count == integer(1))
                }),
        );
        let mut texts = vec![];
        for name in short {
            let before = only(&["per", "each"]).into_iter();
            texts.extend(before.map(|w| format!("12 USD {}", join(w, &format!("5 {name}")))));
            let after = only(&["per-after"]).into_iter();
            texts.extend(after.map(|w| format!("5 {name} {w} 12 USD")));
        }
        for text in &texts {
            let response = e.answer(text, &r);
            let first = response.answers.first().map_or("", |a| a.text.as_str());
            assert!(first.contains("USD/"), "{code} {text}: {first}");
        }
        texts.len()
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

/// An article belongs to a numeral before everything that the numeral can
/// count, and a percentage is the same with it and without it.
#[test]
fn an_article_can_stand_between_a_fraction_and_a_percentage() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let roles = &e.parser.data.languages[0].roles;
        // A word that also asks for a form asks for a percentage here.
        let targets = phrases(roles, &["to", "in"]);
        let mut articles = phrases(roles, &["article"]);
        articles.retain(|word| !word.contains('_') && !targets.contains(word));
        let answer = |text: &str| {
            let response = e.answer(text, &r);
            response.answers.into_iter().next().map(|a| a.text)
        };
        for (i, word) in articles.iter().enumerate() {
            let (half, rest) = (["1/2", "0.5"][i % 2], ["", " * 80 EUR"][i % 2]);
            for rest in [rest, " * 300"] {
                let text = format!("{half} {word} %{rest}");
                let plain = answer(&format!("{half} %{rest}"));
                assert!(plain.is_some());
                assert_eq!(answer(&text), plain, "{code} {text}");
            }
        }
        articles.len()
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}

/// A word for multiplication has the precedence of the sign, even if it can
/// also join the two sides of something.
#[test]
fn a_word_for_multiplication_follows_a_division_like_the_sign() {
    let counts = pool::map(language_codes(), 4, |code| {
        let e = Engine::new(vec![code.into()], "en").unwrap();
        let r = request("en");
        let operators = e.parser.data.languages[0].operators.iter();
        let times = operators.filter(|w| w.operator == unitcast_parser::Operator::Multiply);
        let mut count = 0;
        for word in times {
            for (left, right, expected) in [
                ("90 km / 2 h", "3", "135 km/h"),
                ("80 EUR / 4 kg", "3 kg", "60.00 EUR"),
            ] {
                let text = format!("{left} {}", join(&word.phrase, right));
                let response = e.answer(&text, &r);
                let first = response.answers.first().map(|a| a.text.as_str());
                assert_eq!(first, Some(expected), "{code} {text}");
                count += 1;
            }
        }
        count
    });
    assert!(counts.into_iter().sum::<usize>() > 0);
}
