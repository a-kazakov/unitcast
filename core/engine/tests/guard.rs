#![forbid(unsafe_code)]
#![allow(
    clippy::unwrap_used,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects
)]
//! The same query for things of one kind gives answers of the same shape, in every language.
//! The most frequent shape is the rule, except for targets and versions, where the rule is known.
//! `core/data/test/differences.txt` has the exceptions and their reasons.
#[path = "support/differences.rs"]
pub mod differences;
#[path = "support/meets.rs"]
mod meets;
#[path = "support/pool.rs"]
mod pool;
mod support;

use differences::{Case, is_named, problems, rows};
use std::collections::{BTreeMap, BTreeSet};
use std::sync::Arc;
use support::*;
use unitcast::{Engine, Kind, Request, Response, language_codes};
use unitcast_catalog::{Catalog, Factor, Language, key, language_files};
use unitcast_number::integer;
use unitcast_parser::{CatalogUnit, PrintedWords, UnitPlace, UnitSpelling};

/// Patterns without a word. All languages have the same rule.
const SIGNS: &[&str] = &[
    "7 {a}",
    "7 {symbol}",
    "-7 {a}",
    "2 * 7 {a}",
    "7 {a} * 2",
    "7 {a} * 1.5",
    "7 {a} / 3",
    "7 {a} + 7 {a}",
    "7 {a} / (30 h)",
    "1 / (7 {a})",
    "7 {a} → {b}",
    "5k {a}",
    "5M {a}",
];
/// Patterns with a word of the language. It decides the order, so each language has its own rule.
const WORDS: &[&str] = &[
    "7 {a} {in} {b}",
    "{b} {in} 7 {a}",
    "7 {a} {per} 3 h",
    "5 kg {at} 10 {a}",
    "12 kg {each} 3 {a}",
    "10 {by} 5 {a}",
    "20% {off} 7 {a}",
    "7 {a} {for} 5 {person}",
    "5 {person} {for} 7 {a}",
    "{part 2} {a}",
    "7 {a} {and-half}",
];

/// The other units in the patterns.
const FIXED: &[(&str, &str)] = &[(" h", "hour"), ("kg", "kilogram"), ("{person}", "person")];

/// A unit for each kind of quantity and the next one of the same kind.
struct Thing {
    a: String,
    b: Option<String>,
}

/// What a unit measures. Some quantities have the same dimension, but are written as another quotient.
fn quantity(unit: &CatalogUnit) -> String {
    format!("{:?} {:?}", unit.dimension, unit.rate)
}

/// The first units of each kind, in the order of the catalog. A unit with a rate of its own, such
/// as a currency, differs in kind from the units defined by it.
fn things(catalog: &Catalog) -> Vec<Thing> {
    let units = catalog.units.iter().filter(|u| u.usual.is_none());
    let mut kinds = Vec::<(_, Thing)>::new();
    for unit in units {
        let has_rate = unit.standard.as_ref() == Some(&unit.id);
        let kind = (quantity(unit), has_rate);
        match kinds.iter_mut().find(|(k, _)| *k == kind) {
            None => kinds.push((
                kind,
                Thing {
                    a: unit.id.clone(),
                    b: None,
                },
            )),
            Some((_, thing)) if thing.b.is_none() && thing.a != unit.id => {
                thing.b = Some(unit.id.clone());
            }
            Some(_) => {}
        }
    }
    kinds.into_iter().map(|(_, thing)| thing).collect()
}

/// The phrases of the language for a key that can be used alone.
fn phrases(code: &str, key: &str) -> Vec<&'static str> {
    let files = language_files(code).unwrap();
    let mut rows = files.words.lines().chain(files.calendar.lines());
    let row = rows.find_map(|row| row.strip_prefix(key)?.strip_prefix(": "));
    row.into_iter()
        .flat_map(|row| row.split(", "))
        .filter(|w| *w != "-" && !w.contains(['_', '!']))
        .collect()
}

fn phrase(code: &str, key: &str) -> Option<&'static str> {
    phrases(code, key).first().copied()
}

struct Reader {
    code: &'static str,
    engine: Arc<Engine>,
    request: Request,
    words: Language,
}

impl Reader {
    fn new(catalog: &Catalog, code: &'static str) -> Self {
        Self {
            code,
            engine: engine(&[code], code),
            request: request(code),
            words: catalog.language(code).unwrap(),
        }
    }

    fn answer(&self, text: &str) -> Response {
        self.engine.answer(text, &self.request)
    }

    fn symbol(&self, id: &str) -> String {
        self.words
            .symbol_of(id, UnitPlace::After(Some(&integer(7))))
    }

    fn name(&self, id: &str) -> String {
        self.words.name_of(id, UnitPlace::After(Some(&integer(7))))
    }

    /// A spelling with this meaning only. A word with several meanings is no evidence of the unit.
    fn spelling(&self, id: &str) -> String {
        [self.name(id), self.symbol(id)]
            .into_iter()
            .find(|name| {
                let r = self.answer(&format!("7 {name}"));
                r.units == [id] && r.menus.is_empty()
            })
            .unwrap_or_else(|| self.name(id))
    }

    /// A number in the writing of the language, as in the patterns.
    fn plain(&self, number: &str) -> String {
        let locale = &self.request.locale;
        number
            .chars()
            .filter(|c| Some(*c) != locale.group_separator)
            .map(|c| {
                if c == locale.decimal_separator {
                    '.'
                } else {
                    c
                }
            })
            .collect()
    }

    /// The query, or nothing if the language has no word for it.
    fn query(&self, pattern: &str, things: &BTreeMap<&str, String>) -> Option<String> {
        let point = self.request.locale.decimal_separator.to_string();
        let mut text = String::new();
        let mut rest = pattern;
        while let Some((before, mark)) = rest.split_once('{') {
            let (key, after) = mark.split_once('}')?;
            text.push_str(&before.replace('.', &point));
            match things.get(key) {
                Some(name) => text.push_str(name),
                None => text.push_str(phrase(self.code, key)?),
            }
            rest = after;
        }
        Some(text + &rest.replace('.', &point))
    }

    /// All forms of the name of a unit.
    fn forms(&self, id: &str) -> Vec<String> {
        // Languages have a form of their own for many of the first numbers.
        let numbers = (1..=21).chain([100, 5000, 5_000_000]).map(integer);
        let numbers = numbers.collect::<Vec<_>>();
        let places = numbers.iter().map(|n| UnitPlace::After(Some(n)));
        let places = places.chain([UnitPlace::Each, UnitPlace::Alone]);
        // An ambiguous name can be printed with its unambiguous symbol.
        let forms = places.flat_map(|place| {
            [
                self.words.name_of(id, place),
                self.words.symbol_of(id, place),
            ]
        });
        forms.collect::<BTreeSet<_>>().into_iter().collect()
    }

    /// The parsed line with `A` and `B` for the two units, `U` for other names and `n` for
    /// numbers, or `error`.
    fn line(&self, r: &Response, own: &[String], other: &[String]) -> String {
        let (None, Some(parsed)) = (&r.error, &r.parsed) else {
            return "error".into();
        };
        let text = parsed.text.encode_utf16().collect::<Vec<_>>();
        let cut = |start: usize, end: usize| String::from_utf16_lossy(&text[start..end]);
        let mut segments = parsed
            .segments
            .iter()
            .map(|s| s.printed)
            .collect::<Vec<_>>();
        segments.sort_by_key(|s| (s.start, s.end));
        let (mut line, mut end) = (String::new(), 0);
        for s in segments {
            if s.start < end || s.start == s.end {
                continue;
            }
            line.push_str(&cut(end, s.start));
            let word = cut(s.start, s.end);
            let is_number = |c: char| c.is_numeric() || c.is_whitespace() || ".,’'".contains(c);
            line.push(match () {
                () if word.chars().all(is_number) => 'n',
                () if own.contains(&word) => 'A',
                () if other.contains(&word) => 'B',
                () => 'U',
            });
            end = s.end;
        }
        line.push_str(&cut(end, text.len()));
        // The direction and the separator belong to the language.
        line.replace('←', "→").replace(';', ",")
    }
}

/// Whether the answers in units that are not in the query have a button each.
fn buttons(r: &Response) -> Option<&'static str> {
    let keys = r
        .answers
        .iter()
        .filter(|a| a.kind == Kind::Quantity)
        .filter_map(|a| a.key.as_ref())
        .filter(|key| !r.units.contains(key))
        .collect::<Vec<_>>();
    let offered = keys
        .iter()
        .filter(|key| r.buttons.iter().any(|b| b.key == ***key))
        .count();
    match offered {
        _ if keys.is_empty() => None,
        0 => Some("none"),
        n if n == keys.len() => Some("all"),
        _ => Some("some"),
    }
}

fn in_languages(check: impl Fn(&Reader) -> Vec<(&'static str, Case)> + Sync) -> Cases {
    let catalog = Catalog::load().unwrap();
    let found = pool::map(language_codes(), 8, |code| {
        check(&Reader::new(&catalog, code))
    });
    let mut cases = Cases::new();
    for (name, case) in found.into_iter().flatten() {
        cases.entry(name).or_default().push(case);
    }
    cases
}

type Cases = BTreeMap<&'static str, Vec<Case>>;

/// The shape of the majority is the rule.
fn compare(cases: &Cases) {
    let found = cases
        .iter()
        .flat_map(|(check, cases)| problems(check, cases, rows()))
        .collect::<Vec<_>>();
    report(&found);
}

fn report(found: &[String]) {
    assert!(
        found.is_empty(),
        "{} differences, see core/data/test/differences.txt:\n{}",
        found.len(),
        found.join("\n")
    );
}

/// The list names kinds, patterns and languages. Whatever it names is always included, and as much
/// of the rest as it takes
/// to have every pair of them and to find a rule. The rule of a pattern with a word is that of one language.
#[test]
fn every_kind_of_quantity_in_every_pattern() {
    let catalog = Catalog::load().unwrap();
    let things = things(&catalog);
    let dimension = |id: &str| &catalog.unit(id).unwrap().dimension;
    let cases = in_languages(|reader| {
        let mut cases = vec![];
        let person = reader.name("person");
        let language = language_codes().position(|c| c == reader.code).unwrap();
        for (number, thing) in things.iter().enumerate() {
            let own = reader.forms(&thing.a);
            let other = thing.b.as_ref().map(|b| reader.forms(b));
            let other = other.unwrap_or_default();
            let mut names = BTreeMap::from([
                ("a", reader.spelling(&thing.a)),
                ("symbol", reader.symbol(&thing.a)),
                ("person", person.clone()),
            ]);
            if let Some(b) = &thing.b {
                names.insert("b", reader.spelling(b));
            }
            for (i, pattern) in SIGNS.iter().chain(WORDS).enumerate() {
                if pattern.contains("{b}") && thing.b.is_none()
                    || !meets::meets(if i < SIGNS.len() { 7 } else { 3 }, [language, number, i])
                        && !["line", "buttons", "digits", "copies"]
                            .iter()
                            .any(|check| is_named(check, pattern, &thing.a, reader.code))
                {
                    continue;
                }
                let Some(text) = reader.query(pattern, &names) else {
                    continue;
                };
                let r = reader.answer(&text);
                let mut add = |check, pool: &str, shape: String| {
                    let case = Case {
                        pool: pool.into(),
                        pattern: (*pattern).into(),
                        thing: thing.a.clone(),
                        language: reader.code.into(),
                        shape,
                    };
                    cases.push((check, case));
                };
                // Amounts with the same dimension cancel each other, whatever they measure.
                let cancels = FIXED.iter().any(|(mark, id)| {
                    pattern.contains(mark) && dimension(id) == dimension(&thing.a)
                });
                // A fixed operand can supply a denominator. Compare all
                // rates that admit the same cancellation in this grammar.
                let supplied = catalog
                    .unit(&thing.a)
                    .unwrap()
                    .rate
                    .as_ref()
                    .is_some_and(|rate| {
                        FIXED.iter().any(|(mark, id)| {
                            pattern.contains(mark) && dimension(id) == &rate.denominator
                        })
                    });
                if supplied && i >= SIGNS.len() {
                    let pool = format!("{pattern} {}, denominator supplied", reader.code);
                    add("line", &pool, reader.line(&r, &own, &other));
                } else if cancels {
                    let shape = match r.answers.first() {
                        None => "error".into(),
                        Some(first) => format!("{:?}", first.kind),
                    };
                    add("line", &format!("{pattern}, the same dimension"), shape);
                } else if i < SIGNS.len() {
                    add("line", pattern, reader.line(&r, &own, &other));
                } else {
                    let pool = format!("{pattern} {}", reader.code);
                    add("line", &pool, reader.line(&r, &own, &other));
                }
                if let Some(offered) = buttons(&r)
                    && i < SIGNS.len()
                    && !pattern.contains('→')
                {
                    add("buttons", "", offered.into());
                }
                let own = r
                    .answers
                    .iter()
                    .find(|a| a.key.as_ref() == Some(&thing.a) && a.kind == Kind::Quantity);
                if let Some(own) = own
                    && ["7 {a} * 1.5", "7 {a} / 3"].contains(pattern)
                {
                    add("digits", pattern, reader.plain(&own.number));
                }
                if let Some(first) = r.answers.first().filter(|a| a.kind == Kind::Quantity) {
                    let ways = first.copies.iter().map(|c| format!("{:?}", c.way));
                    let ways = ways.filter(|w| w != "Exact" && w != "Formatted");
                    add("copies", "", ways.collect::<Vec<_>>().join("; "));
                }
            }
        }
        cases
    });
    compare(&cases);
}

/// The parts of an amount in several units look like the same amounts alone.
#[test]
fn sums_of_units() {
    let catalog = Catalog::load().unwrap();
    let cases = in_languages(|reader| {
        let mut cases = vec![];
        for set in &catalog.sets {
            let factor = |id: &str| catalog.unit(id).unwrap().scale.factor.clone();
            let smallest = set.units.last().unwrap();
            // Two or three of each unit, written in the smallest one.
            let parts = set.units.iter().zip([3, 2, 2, 2, 2]);
            let total = parts
                .clone()
                .map(|(id, n)| factor(id) * integer(n) / factor(smallest))
                .reduce(|a, b| a + b)
                .unwrap();
            let target = set.units.iter().map(|id| reader.name(id));
            let target = target.collect::<Vec<_>>().join("+");
            let text = format!("{} {} → {target}", total.numer(), reader.name(smallest));
            let alone = parts
                .map(|(id, n)| {
                    let name = reader.name(id);
                    let r = reader.answer(&format!("{n} {name} → {name}"));
                    r.answers.first().map_or(String::new(), |a| a.text.clone())
                })
                .collect::<Vec<_>>();
            let r = reader.answer(&text);
            let sum = r.answers.first().map_or("", |a| &a.text);
            let shape = if sum == alone.join(" ") {
                "the parts with a space"
            } else if r.error.is_some() {
                "error"
            } else if sum.contains(' ') {
                "other parts with a space"
            } else {
                "joined"
            };
            cases.push(Case {
                pool: String::new(),
                pattern: "{sum}".into(),
                thing: set.units[0].clone(),
                language: reader.code.into(),
                shape: shape.into(),
            });
        }
        cases.into_iter().map(|c| ("sums", c)).collect()
    });
    compare(&cases);
}

/// A word that only names a target, one that also divides, and a phrase that ends in such a word.
const ONLY_IN: &str = "7 {a} {in} {b}";
const IN_OR_PER: &str = "7 {a} {in or per} {b}";
const PHRASE_IN_PER: &str = "7 {a} {is in or per} {b}";

fn first(r: &Response) -> Option<(&Option<String>, &String)> {
    r.answers.first().map(|a| (&a.key, &a.text))
}

/// The units for each word after a number. The words are in lowercase.
type Words = BTreeMap<String, BTreeSet<String>>;

fn words<'a>(spellings: impl Iterator<Item = &'a UnitSpelling>) -> Words {
    let mut words = Words::new();
    for s in spellings.filter(|s| s.written_after) {
        if let [(id, 1)] = &s.reading.factors[..] {
            let units = words.entry(s.text.to_lowercase()).or_default();
            units.insert(id.clone());
        }
    }
    words
}

fn units_of<'a>(words: &'a Words, word: &str) -> impl Iterator<Item = &'a String> {
    words.get(&word.to_lowercase()).into_iter().flatten()
}

/// What the name of a unit can stand for, by its spellings in the language. A name such as `N·m` is also a product of
/// other units, if it measures the same.
fn meanings(catalog: &Catalog, words: &Words, id: &str, name: &str) -> Vec<Vec<Factor>> {
    let mut products = vec![vec![]];
    for part in name.split(['·', '⋅', '×']) {
        let with = |product: &Vec<Factor>| {
            let product = product.clone();
            units_of(words, part).map(move |id| [&product[..], &[(id.clone(), 1)]].concat())
        };
        products = products.iter().flat_map(with).collect();
    }
    let dimension = Some(&catalog.unit(id).unwrap().dimension);
    products.retain(|p| p.len() == 1 || catalog.dimension(p).as_ref() == dimension);
    let units = units_of(words, name).map(String::as_str).chain([id]);
    let units = units.map(|id| vec![(id.into(), 1)]);
    products.into_iter().chain(units).collect()
}

/// The unit in the denominator of a written rate, such as `km` in `L/100 km`, by the spellings of the rate.
fn denominators(catalog: &Catalog, words: &Words, rate: &CatalogUnit) -> BTreeSet<String> {
    let Some(shape) = rate.rate.as_ref().filter(|r| r.written) else {
        return BTreeSet::new();
    };
    let written = words.iter().filter(|(_, units)| units.contains(&rate.id));
    let below = written.filter_map(|(word, _)| word.rsplit_once('/'));
    let units = below.flat_map(|(_, unit)| {
        let is_number = |c: char| c.is_ascii_digit() || c.is_whitespace();
        units_of(words, unit.trim_start_matches(is_number))
    });
    let is_below = |id: &&String| catalog.unit(id).unwrap().dimension == shape.denominator;
    units.filter(is_below).cloned().collect()
}

/// The units that the answer has to be in, if the source converts to the target: it measures the same or the inverse, or
/// it is the numerator of a written rate, which keeps its denominator.
fn fitting(
    catalog: &Catalog,
    source: &CatalogUnit,
    below: &BTreeSet<String>,
    to: &[Factor],
) -> Vec<String> {
    let dimension = catalog.dimension(to).unwrap();
    let is_same = match to {
        [(id, 1)] => quantity(source) == quantity(catalog.unit(id).unwrap()),
        _ => source.rate.is_none() && source.dimension == dimension,
    };
    let rate = source.rate.as_ref().filter(|r| r.written);
    if is_same || source.dimension == dimension.inverse() {
        vec![key(to)]
    } else if rate.is_some_and(|r| r.numerator == dimension) {
        let with = |unit: &String| key(&[to, &[(unit.clone(), -1)]].concat());
        below.iter().map(with).collect()
    } else {
        vec![]
    }
}

fn has_target(r: &Response) -> bool {
    let parsed = r.parsed.as_ref();
    parsed.is_some_and(|p| p.text.contains(['→', '←']))
}

/// The words before a target, by what else they mean. The patterns differ, so each of
/// them has its own rule.
fn targets(code: &str) -> Vec<(&'static str, &'static str)> {
    let divides = phrases(code, "per");
    let (mut only, mut also, mut ends) = (vec![], vec![], vec![]);
    for word in phrases(code, "in") {
        let last = word.rsplit_once(' ').map(|(_, last)| last);
        if divides.contains(&word) {
            also.push((IN_OR_PER, word));
        } else if last.is_some_and(|last| divides.contains(&last)) {
            ends.push((PHRASE_IN_PER, word));
        } else {
            only.push((ONLY_IN, word));
        }
    }
    only.truncate(1);
    also.truncate(1);
    // Some of these phrases fall apart, and others of the same language do not.
    [only, also, ends].concat()
}

/// For each thing as the source and as the target, the units that the answer can be in. All meanings of the names count,
/// or only the written ones, without the abbreviations that are derived next to another symbol with the same letters.
fn all_fitting(
    catalog: &Catalog,
    reader: &Reader,
    things: &[Thing],
    derived: bool,
) -> Vec<Vec<BTreeSet<String>>> {
    let mut spellings = reader.words.spellings(catalog).unwrap();
    spellings.retain(|s| derived || !(s.abbreviated && s.exact_alternative));
    // A part of another unit, such as of an angle, can be a target, but no amount begins with it.
    let (words_of_targets, words_of_sources) = (
        words(spellings.iter()),
        words(spellings.iter().filter(|s| !s.part)),
    );
    let meanings =
        |words: &Words, thing: &Thing| meanings(catalog, words, &thing.a, &reader.name(&thing.a));
    let targets = things
        .iter()
        .map(|t| meanings(&words_of_targets, t))
        .collect::<Vec<_>>();
    let row = |source: &Thing| {
        let units = meanings(&words_of_sources, source)
            .into_iter()
            .filter(|m| m.len() == 1);
        let units = units.map(|m| {
            let unit = &**catalog.unit(&m[0].0).unwrap();
            (unit, denominators(catalog, &words_of_targets, unit))
        });
        let units = units.collect::<Vec<_>>();
        let cell = |targets: &Vec<Vec<Factor>>| {
            let pairs = units
                .iter()
                .flat_map(|unit| targets.iter().map(move |to| (unit, to)));
            let fitting = pairs.flat_map(|((unit, below), to)| fitting(catalog, unit, below, to));
            fitting.collect()
        };
        targets.iter().map(cell).collect()
    };
    things.iter().map(row).collect()
}

/// An amount converts to a target of another kind if a unit with that name fits, whatever word comes before
/// it. Without one it is an error, or the same as with a division sign if the word also divides. Every pair is checked in
/// at least one language, related ones in every third, and those of the list in the languages that it names. A derived
/// abbreviation comes last, so a division of two written symbols comes before it.
#[test]
fn targets_of_another_kind() {
    let catalog = Catalog::load().unwrap();
    let things = things(&catalog);
    let unit = |id: &str| &**catalog.unit(id).unwrap();
    let cases = in_languages(|reader| {
        let names = things.iter().map(|t| reader.name(&t.a)).collect::<Vec<_>>();
        let written = all_fitting(&catalog, reader, &things, false);
        let all_fitting = all_fitting(&catalog, reader, &things, true);
        let index = language_codes().position(|c| c == reader.code).unwrap();
        let targets = targets(reader.code);
        let mut shapes = BTreeMap::<_, BTreeSet<_>>::new();
        for (i, a) in things.iter().enumerate() {
            for (j, b) in things.iter().enumerate() {
                let is_mine = (i + j) % things.len() == index % things.len();
                let source = unit(&a.a);
                let fitting = &all_fitting[i][j];
                let target = unit(&b.a);
                let is_related = !fitting.is_empty()
                    || !all_fitting[j][i].is_empty()
                    || source.dimension == target.dimension;
                let pair = format!("{} → {}", a.a, b.a);
                let is_chosen = || {
                    let mut patterns = targets.iter().map(|(pattern, _)| *pattern);
                    meets::meets(3, [i, j, index])
                        || is_named("targets", "7 {a} → {b}", &pair, reader.code)
                        || patterns.any(|p| is_named("targets", p, &pair, reader.code))
                };
                if quantity(source) == quantity(target) || !is_mine && !(is_related && is_chosen())
                {
                    continue;
                }
                let answer = |sign: &str| {
                    let (from, to) = (&names[i], &names[j]);
                    reader.answer(&format!("7 {from} {sign} {to}"))
                };
                let shape = |r: &Response| match first(r) {
                    None => "error",
                    Some((Some(key), _)) if fitting.contains(key) => "a fitting unit",
                    Some(_) if !has_target(r) => "no target",
                    Some((Some(key), _)) if *key == b.a => "the unit",
                    _ => "another unit",
                };
                let quotient = answer("/");
                for (pattern, word) in [("7 {a} → {b}", "→")].iter().chain(&targets) {
                    let answer = answer(word);
                    let divides = *pattern == IN_OR_PER && first(&answer) == first(&quotient);
                    let rule = match *pattern {
                        IN_OR_PER if written[i][j].is_empty() => "the quotient",
                        _ if !fitting.is_empty() => "a fitting unit",
                        _ => "error",
                    };
                    let shape = if divides {
                        "the quotient"
                    } else {
                        shape(&answer)
                    };
                    // Whether a phrase falls apart does not depend on the units.
                    let thing = if *pattern == PHRASE_IN_PER && !is_related {
                        "unrelated units".into()
                    } else {
                        pair.clone()
                    };
                    let key = (*pattern, rule, thing);
                    shapes.entry(key).or_default().insert(shape);
                }
            }
        }
        let case =
            |((pattern, rule, thing), mut shapes): ((&str, &str, String), BTreeSet<&str>)| {
                if shapes.len() > 1 {
                    shapes.remove(rule);
                }
                Case {
                    pool: rule.into(),
                    pattern: pattern.into(),
                    thing,
                    language: reader.code.into(),
                    shape: shapes.into_iter().collect::<Vec<_>>().join(" and "),
                }
            };
        let cases = shapes.into_iter().map(case);
        cases.map(|c| ("targets", c)).collect()
    });
    // Each pool has the name of its rule.
    let rules = ["error", "a fitting unit", "the quotient"];
    let rules = rules.map(|rule| (rule, rule)).into();
    let cases = &cases["targets"];
    report(&differences::differences("targets", cases, &rules, rows()));
}

/// Words that every language has do the same in each of them.
#[test]
fn words_of_every_language() {
    let cases = in_languages(|reader| {
        let mut cases = vec![];
        let name = |id: &str| reader.name(id);
        let mut queries = ["now", "today", "noon", "midnight"]
            .map(|key| {
                (
                    "{word} alone",
                    key,
                    phrase(reader.code, key).map(String::from),
                )
            })
            .to_vec();
        let (degree, hour) = (name("degree"), name("hour"));
        for (thing, text) in [
            ("names", format!("40 {degree} 21 {}", name("arcminute"))),
            ("minute", format!("40 {degree} 21 {}", name("minute"))),
            ("symbol", format!("40° 21 {}", reader.symbol("minute"))),
            ("min", "40° 21 min".into()),
        ] {
            queries.push(("40 {degree} 21 {minute}", thing, Some(text)));
        }
        queries.push((
            "5 {hour} 21 {minute}",
            "minute",
            Some(format!("5 {hour} 21 {}", name("minute"))),
        ));
        queries.push((
            "20% {on} 80",
            "on",
            phrase(reader.code, "on").map(|w| format!("20% {w} 80")),
        ));
        for (pattern, thing, text) in queries {
            let Some(text) = text else { continue };
            let r = reader.answer(&text);
            let line = r.parsed.as_ref().map_or("", |p| &p.text);
            let shape = match pattern {
                _ if r.error.is_some() => "error".into(),
                "40 {degree} 21 {minute}" => r.units.join(" + "),
                "20% {on} 80" => line.chars().filter(|c| "+×".contains(*c)).collect(),
                _ => "answer".into(),
            };
            cases.push(Case {
                pool: pattern.into(),
                pattern: pattern.into(),
                thing: thing.into(),
                language: reader.code.into(),
                shape,
            });
        }
        cases.into_iter().map(|c| ("words", c)).collect()
    });
    compare(&cases);
}

/// The units of the same dimension as this one that a word means, from its spellings in the language.
fn versions(catalog: &Catalog, spellings: &[UnitSpelling], id: &str, word: &str) -> Vec<String> {
    let dimension = &catalog.unit(id).unwrap().dimension;
    let folded = word.to_lowercase();
    let written = spellings
        .iter()
        .filter(|s| s.written_after && !s.part && s.text.to_lowercase() == folded)
        .collect::<Vec<_>>();
    // The case of a letter orders the readings. Only some of them go without their own case.
    let is_exact = written.iter().any(|s| s.text == word);
    let mut versions = vec![];
    for s in written {
        let [(id, 1)] = &s.reading.factors[..] else {
            continue;
        };
        if (s.text == word || !s.exact_alternative || !is_exact)
            && s.reading.count == integer(1)
            && catalog.unit(id).is_some_and(|u| u.dimension == *dimension)
            && !versions.contains(id)
        {
            versions.push(id.clone());
        }
    }
    versions
}

/// The plain name of a unit offers every unit that it is a spelling of, in every place and language:
/// in the menu of a source, and as the answers for a target. Here the rule is known, and not the
/// majority. Each language has every name with one or two of the patterns.
#[test]
fn versions_of_a_unit() {
    let catalog = Catalog::load().unwrap();
    let cases = in_languages(|reader| {
        let spellings = reader.words.spellings(&catalog).unwrap();
        let mut words = BTreeSet::new();
        for (id, word) in &reader.words.plain_names {
            let versions = versions(&catalog, &spellings, id, word);
            if versions.len() > 1 {
                words.insert((versions, word));
            }
        }
        let language = language_codes().position(|c| c == reader.code).unwrap();
        let mut cases = vec![];
        for (number, (versions, word)) in words.into_iter().enumerate() {
            let thing = versions.join(" and ");
            let has_zero = |id: &String| catalog.unit(id).unwrap().arbitrary_zero;
            let dimension = &catalog.unit(&versions[0]).unwrap().dimension;
            let source = catalog
                .units
                .iter()
                .find(|u| u.dimension == *dimension && !versions.contains(&u.id));
            let patterns = ["7 {a}", "7 {a} * 2", "7 {a} / (30 h)", "7 {b} → {a}"];
            for (i, pattern) in patterns.into_iter().enumerate() {
                if !meets::meets(3, [language, number, i])
                    && !is_named("versions", pattern, &thing, reader.code)
                {
                    continue;
                }
                // A scale with its own zero has no multiples.
                let is_scaled = pattern.contains(['*', '/']);
                let valid = versions.iter().filter(|id| !is_scaled || !has_zero(id));
                let valid = valid.collect::<Vec<_>>();
                let mut names = BTreeMap::from([("a", word.clone())]);
                if let Some(b) = source {
                    names.insert("b", reader.spelling(&b.id));
                }
                if valid.len() < 2 || pattern.contains("{b}") && source.is_none() {
                    continue;
                }
                let r = reader.answer(&reader.query(pattern, &names).unwrap());
                let is_offered = |id: &String| {
                    if pattern.contains('→') {
                        return r.answers.iter().any(|a| a.key.as_ref() == Some(id));
                    }
                    let reading = format!("1*{id}^1");
                    let mut options = r.menus.iter().flat_map(|m| &m.options);
                    r.units.contains(id) || options.any(|o| o.reading == reading)
                };
                let missing = valid.iter().filter(|id| !is_offered(id));
                let missing = missing.map(|id| id.as_str()).collect::<Vec<_>>();
                cases.push(Case {
                    pool: String::new(),
                    pattern: pattern.into(),
                    thing: thing.clone(),
                    language: reader.code.into(),
                    shape: match &missing[..] {
                        [] => "all".into(),
                        ids => format!("without {}", ids.join(" and ")),
                    },
                });
            }
        }
        cases.into_iter().map(|c| ("versions", c)).collect()
    });
    let rules = BTreeMap::from([("", "all")]);
    report(&differences::differences(
        "versions",
        &cases["versions"],
        &rules,
        rows(),
    ));
}

/// A number and the next one are read in the same way: around the lengths of the months, the years,
/// the days and the hours, and around one.
#[test]
fn neighbouring_numbers() {
    let whole = || {
        [2..=12, 20..=34, 58..=62, 89..=92, 363..=367]
            .into_iter()
            .flatten()
    };
    let cases = in_languages(|reader| {
        let own = reader.forms("kilometer");
        let point = reader.request.locale.decimal_separator.to_string();
        let mut cases = vec![];
        let language = language_codes().position(|c| c == reader.code).unwrap();
        let mut number = 0;
        let mut ask = |pattern: &str, n: String, day: &str| {
            // Each language has every pattern and every third number, rotating through them.
            number += 1;
            if !meets::meets(3, [language, number, number / 4])
                && !is_named("numbers", pattern, &n, reader.code)
            {
                return;
            }
            let written = n.replace('.', &point);
            let names = BTreeMap::from([("n", written), ("day", day.into())]);
            let Some(text) = reader.query(pattern, &names) else {
                return;
            };
            let r = reader.answer(&text);
            let unit = r.answers.first().and_then(|a| a.key.clone());
            let mut shape = vec![reader.line(&r, &own, &[])];
            shape.extend(unit);
            shape.extend(r.units);
            cases.push(Case {
                pool: format!("{pattern} {}", reader.code),
                pattern: pattern.into(),
                thing: n,
                language: reader.code.into(),
                shape: shape.join(", "),
            });
        };
        for n in whole() {
            let place = UnitPlace::After(Some(&integer(n)));
            let day = reader.words.name_of("day", place);
            for pattern in [
                "20 EUR / ({n} {day})",
                "20 EUR {per} {n} {day}",
                "10 km {n}",
                "{n} km",
            ] {
                ask(pattern, n.to_string(), &day);
            }
        }
        for n in (12..=36).chain(58..=62) {
            ask("10 km {in} {n}:30", n.to_string(), "");
        }
        for tenths in 1..=20 {
            let n = format!("{}.{}", tenths / 10, tenths % 10);
            ask("{n} {off} 80", n, "");
        }
        cases.into_iter().map(|c| ("numbers", c)).collect()
    });
    compare(&cases);
}
