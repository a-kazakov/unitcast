#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

//! Compare natural-language calculations to their symbolic forms, with
//! special attention to words that can either divide units or convert.

mod support;
use std::collections::{BTreeMap, BTreeSet};
use support::{engine, request};
use unitcast::language_codes;
use unitcast_catalog::{Catalog, Language};
use unitcast_number::integer;
use unitcast_parser::{PrintedWords, RoleWord, UnitPlace};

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

#[derive(Clone, PartialEq, Eq, PartialOrd, Ord)]
struct Pair {
    words: String,
    signs: String,
}
impl Pair {
    fn new(words: String, signs: String) -> Self {
        Self { words, signs }
    }
    fn then(&self, rhs: &Self) -> Self {
        Self::new(
            format!("{} {}", self.words, rhs.words),
            format!("{} {}", self.signs, rhs.signs),
        )
    }
    fn product(&self, left: &str, word: &str) -> Self {
        Self::new(
            format!("{left} {}", join(word, &self.words)).trim().into(),
            format!("{left} * {}", self.signs).trim().into(),
        )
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
    }
    fn conversion(&self, id: &str, below: Option<&str>) -> Pair {
        let name = self.alone(id);
        let mut pair = Pair::new(join(self.into, &name), format!("→ {name}"));
        if let Some(b) = below {
            let below = self.each(b);
            pair.words.push(' ');
            pair.words.push_str(&join(self.per, &below));
            pair.signs.push('/');
            pair.signs.push_str(&below);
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
            .map(|word| rate.then(&Pair::new(join(word, &amount), format!("* {amount}"))))
            .chain(self.at.iter().map(|word| rate.product(&amount, word)))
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
                out.extend(targets.iter().map(|t| rate.then(t)));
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
                    );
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
                out.extend(self.targets(TIME, TIME).iter().map(|t| rate.then(t)));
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
                            .map(|id| rate.then(&self.rate(id, a).product("", word))),
                    );
                }
            }
        }
        for unit in ["second", "millisecond"] {
            for (from, to) in [(unit, "hertz"), ("hertz", unit)] {
                let amount = self.amount(12, from);
                out.insert(Pair::new(amount.clone(), amount).then(&self.conversion(to, None)));
            }
        }
    }
}

fn examples(catalog: &Catalog, code: &str) -> BTreeSet<Pair> {
    let data = catalog.parser_data(&[code.to_owned()], code).unwrap();
    let names = catalog.language(code).unwrap();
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
        let other = phrases(roles, &["per", "and"]);
        let templates = Templates {
            names: &names,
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
            // The variant of this preposition before a consonant cluster
            // cannot stand before the generated amounts.
            at: phrases(roles, &["at"])
                .into_iter()
                .filter(|&w| w != into && w != "во" && !other.contains(&w) && !units.contains(w))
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

fn compare(code: &str, pairs: BTreeSet<Pair>) -> Vec<String> {
    let e = engine(&[code], code);
    let mut r = request(code);
    r.count = 1;
    let mut results = BTreeMap::new();
    let mut answer = |text: String| {
        results
            .entry(text)
            .or_insert_with_key(|text| {
                e.answer(text, &r)
                    .answers
                    .into_iter()
                    .next()
                    .map(|a| a.text)
            })
            .clone()
    };
    let mut failures = vec![];
    for pair in pairs {
        let actual = answer(pair.words.clone());
        let expected = answer(pair.signs.clone());
        if expected.is_none() || actual != expected {
            failures.push(format!(
                "{code} {} {actual:?} → {} {expected:?}",
                pair.words, pair.signs
            ));
        }
    }
    failures
}

#[test]
fn quotients_and_conversions_agree_with_signs() {
    let catalog = Catalog::load().unwrap();
    let codes = language_codes().collect::<Vec<_>>();
    let n = std::thread::available_parallelism().map_or(1, |n| n.get().min(4));
    let failures = std::thread::scope(|scope| {
        let handles = (0..n)
            .map(|i| {
                let catalog = &catalog;
                let codes = &codes;
                scope.spawn(move || {
                    let mut errors = vec![];
                    for &code in codes.iter().skip(i).step_by(n) {
                        let pairs = examples(catalog, code);
                        errors.extend(compare(code, pairs));
                    }
                    errors
                })
            })
            .collect::<Vec<_>>();
        handles
            .into_iter()
            .flat_map(|h| h.join().unwrap())
            .collect::<Vec<_>>()
    });
    assert!(
        failures.is_empty(),
        "{} differences\n{}",
        failures.len(),
        failures.join("\n")
    );
}

#[test]
fn constant_or_length() {
    // The French abbreviation for a foot also names a mathematical constant.
    let pairs = include_str!("fixtures/pi.txt")
        .lines()
        .map(|s| Pair::new(s.replace('π', "pi"), s.into()))
        .collect();
    let errors = compare("fr", pairs);
    assert!(errors.is_empty(), "{}", errors.join("\n"));
}
