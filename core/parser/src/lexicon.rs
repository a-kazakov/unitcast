//! Phrase indexing and language evidence. All construction is local to a
//! parser, with no process-wide interning or locale-sensitive lookups.
use crate::*;
use std::collections::{BTreeMap, BTreeSet};
use unitcast_number::finite_decimal;

#[derive(Clone, Debug, PartialEq, Eq)]
pub enum ConfigError {
    DuplicateRule(String),
    InvalidRelation(String),
    UnknownRole(String),
    MissingUnit(String),
    InvalidSpelling(String),
}

pub struct Parser {
    pub data: ParserData,
    pub(crate) active_languages: Vec<String>,
    pub(crate) defaults: Vec<Production>,
    pub(crate) dimensions: BTreeSet<Dimension>,
    pub(crate) usual_denominators: BTreeSet<Dimension>,
    pub(crate) words: BTreeMap<String, Vec<Word>>,
    units: BTreeMap<String, Vec<usize>>,
    pub(crate) beginnings: BTreeSet<String>,
}

#[derive(Clone, Debug)]
pub(crate) struct Word {
    pub lang: Option<usize>,
    pub exact: Option<String>,
    pub sense: Sense,
    pub id: String,
}
#[derive(Clone, Debug)]
pub(crate) enum Sense {
    Role(Production, Option<i32>),
    Operator(Operator),
    Prefix(i32),
    Suffix(i32),
    Function(FunctionName),
    Constant(Constant),
    Numeral(u32),
    Number(NumberWord),
    Scale(NumberSuffix),
    Month(i32),
    Weekday(i32),
}
pub(crate) type Weights = BTreeMap<String, f64>;

impl Parser {
    /// Whether a target of a conversion can follow this word.
    pub fn introduces_target(&self, word: &str) -> bool {
        self.role_in(&folded_key(word), |p| matches!(p, Production::Target))
    }

    pub fn new(data: ParserData, rules: Vec<Rule>) -> Result<Self, ConfigError> {
        let mut roles = registry(&rules)?;
        if !data.angles.contains(&data.circular) {
            return Err(ConfigError::MissingUnit(data.circular.clone()));
        }
        for id in data.angles.iter().chain([&data.clock]) {
            if !data.units.contains_key(id) {
                return Err(ConfigError::MissingUnit(id.clone()));
            }
        }
        let mut units: BTreeMap<String, Vec<usize>> = BTreeMap::new();
        for (index, spelling) in data.spellings.iter().enumerate() {
            let factors = &spelling.reading.factors;
            if factors.is_empty()
                || factors
                    .iter()
                    .any(|(id, power)| *power == 0 || !data.units.contains_key(id))
            {
                return Err(ConfigError::InvalidSpelling(spelling.text.clone()));
            }
            units
                .entry(folded_key(&phrase_key(&spelling.text)))
                .or_default()
                .push(index);
        }
        // A derived abbreviation has the dimension of its source.
        let dimensions = data
            .spellings
            .iter()
            .filter(|s| !s.abbreviated)
            .filter_map(|s| {
                let [(id, 1)] = s.reading.factors.as_slice() else {
                    return None;
                };
                Some(data.units.get(id)?.dimension.clone())
            })
            .collect();
        let usual_denominators = data
            .spellings
            .iter()
            .flat_map(|s| &s.reading.factors)
            .filter_map(|(id, _)| {
                let rate = data.units.get(id)?.rate.as_ref()?;
                (!rate.written).then(|| rate.denominator.clone())
            })
            .collect();
        let mut words: BTreeMap<String, Vec<Word>> = BTreeMap::new();
        for (index, lang) in data.languages.iter().enumerate() {
            let mut add = |phrase: &str, sense: Sense, id: String, exact: bool| {
                let normalized = phrase_key(phrase);
                words
                    .entry(folded_key(&normalized))
                    .or_default()
                    .push(Word {
                        lang: Some(index),
                        exact: exact.then_some(normalized),
                        sense,
                        id,
                    });
            };
            for word in &lang.roles {
                let Some(parts) = roles.get(word.role.as_str()) else {
                    return Err(ConfigError::UnknownRole(word.role.clone()));
                };
                let id = word
                    .value
                    .map_or_else(|| word.role.clone(), |n| format!("{} {n}", word.role));
                for &part in parts {
                    add(
                        &word.phrase,
                        Sense::Role(part, word.value),
                        id.clone(),
                        word.case_sensitive,
                    )
                }
            }
            for operator in &lang.operators {
                add(
                    &operator.phrase,
                    Sense::Operator(operator.operator),
                    format!("{:?}", operator.operator),
                    false,
                )
            }
            for w in &lang.power_suffixes {
                add(
                    &w.phrase,
                    Sense::Suffix(w.exponent),
                    format!("{} after", w.exponent),
                    false,
                )
            }
            for w in &lang.power_prefixes {
                add(
                    &w.phrase,
                    Sense::Prefix(w.exponent),
                    format!("{} before", w.exponent),
                    false,
                )
            }
            for f in &lang.functions {
                add(
                    &f.phrase,
                    Sense::Function(f.clone()),
                    format!("{:?}{}", f.function, if f.after { " after" } else { "" }),
                    false,
                )
            }
            for n in &lang.number_words {
                let num = finite_decimal(&n.value).unwrap_or_else(|| n.value.to_string());
                let id = if n.kind == NumberWordKind::Fraction {
                    format!("1/{num}")
                } else {
                    num
                };
                add(&n.text, Sense::Number(n.clone()), id, false)
            }
            for n in &lang.number_suffixes {
                add(
                    &n.text,
                    Sense::Scale(n.clone()),
                    n.factor.to_string(),
                    false,
                )
            }
            for (name, &month) in &lang.calendar.months {
                add(name, Sense::Month(month), format!("date {month}"), false)
            }
            for (name, &day) in &lang.calendar.weekdays {
                add(name, Sense::Weekday(day), format!("weekday {day}"), false)
            }
        }
        for f in &data.functions {
            words
                .entry(folded_key(&phrase_key(&f.phrase)))
                .or_default()
                .push(Word {
                    lang: None,
                    exact: None,
                    sense: Sense::Function(f.clone()),
                    id: format!("{:?}", f.function),
                });
        }
        for c in &data.constants {
            words
                .entry(folded_key(&phrase_key(&c.phrase)))
                .or_default()
                .push(Word {
                    lang: None,
                    exact: None,
                    sense: Sense::Constant(c.constant),
                    id: format!("{:?}", c.constant),
                });
        }
        let beginnings = words
            .keys()
            .chain(units.keys())
            .flat_map(|phrase| {
                phrase
                    .match_indices(' ')
                    .filter_map(|(pos, _)| phrase.get(..pos).map(str::to_owned))
            })
            .collect();
        Ok(Self {
            active_languages: data.languages.iter().map(|l| l.code.clone()).collect(),
            data,
            defaults: roles.remove("").unwrap_or_default(),
            dimensions,
            usual_denominators,
            words,
            units,
            beginnings,
        })
    }
    pub(crate) fn abbreviation(&self, key: &str) -> bool {
        let name = format!("{}.", folded_key(key));
        self.units.contains_key(&name) || self.words.contains_key(&name)
    }
    pub(crate) fn function(&self, key: &str) -> Option<&FunctionName> {
        self.words
            .get(&folded_key(key))?
            .iter()
            .find_map(|entry| match &entry.sense {
                Sense::Function(name) if !name.after => Some(name),
                _ => None,
            })
    }
    pub(crate) fn known(&self, key: &str) -> bool {
        self.units.contains_key(key) || self.words.contains_key(key)
    }
    /// Whether the word is only the derived abbreviation of a unit before an
    /// amount. After a number its parts can still be a unit and an ending.
    pub(crate) fn derived_before(&self, key: &str) -> bool {
        self.units.contains_key(key)
            && !self.words.contains_key(key)
            && self
                .entries(key)
                .all(|(_, s)| s.abbreviated && s.written_before && !s.written_after)
    }
    pub(crate) fn language_weights(&self, q: &Query) -> Weights {
        let mut weights: Weights = self
            .data
            .languages
            .iter()
            .enumerate()
            .map(|(index, lang)| {
                (
                    lang.code.clone(),
                    score(
                        Some(index),
                        q.languages.get(&lang.code).copied().unwrap_or_default(),
                    ),
                )
            })
            .collect();
        let best = weights.values().copied().fold(1., f64::max);
        for w in weights.values_mut() {
            *w /= best
        }
        weights
    }
    pub(crate) fn entries(&self, key: &str) -> impl Iterator<Item = (usize, &UnitSpelling)> {
        self.units
            .get(key)
            .into_iter()
            .flatten()
            .filter_map(|&i| Some((i, self.data.spellings.get(i)?)))
    }
    pub fn spellings(&self, phrase: &str, q: &Query) -> Vec<&UnitSpelling> {
        self.ranked(phrase, q, &self.language_weights(q), |_, _| {})
            .into_iter()
            .filter_map(|(i, _, _)| self.data.spellings.get(i))
            .collect()
    }
    pub(crate) fn ranked(
        &self,
        phrase: &str,
        q: &Query,
        weights: &Weights,
        mut primary: impl FnMut(&str, &UnitReading),
    ) -> Vec<(usize, f64, f64)> {
        let mut known = BTreeMap::<Option<&str>, Vec<_>>::new();
        let key = folded_key(phrase);
        for (i, s) in self.entries(&key) {
            let exact = phrase_key(&s.text) == phrase;
            if !exact
                && s.case_sensitive
                && phrase.chars().count() > 1
                && (phrase.contains(' ')
                    || phrase.chars().filter(|c| c.is_alphabetic()).take(2).count() <= 1)
            {
                continue;
            }
            let reading = Reading::Unit(s.reading.clone());
            let local = s.regions.contains(&q.locale.region) || q.local.contains(&reading);
            known
                .entry(s.language.as_deref())
                .or_default()
                .push((i, s, exact, local));
        }
        // Cross-script input remains readable on its own. If a
        // selected vocabulary has local spellings, keep their order
        // ahead of the generic prefix and symbol combinations.
        let native = known
            .values()
            .flatten()
            .filter(|(_, s, _, _)| !s.fallback)
            .map(|(_, s, _, _)| (&s.reading, s.written_before))
            .collect::<BTreeSet<_>>();
        let mut results = Vec::new();
        for language in
            std::iter::once(None).chain(self.data.languages.iter().map(|l| Some(l.code.as_str())))
        {
            let Some(list) = known.get_mut(&language) else {
                continue;
            };
            // A generated abbreviation follows every established spelling
            // with the same letters, even one that is typed in another case.
            list.sort_by_key(|(_, s, exact, _)| {
                (s.abbreviated && s.exact_alternative, !exact, s.unlikely)
            });
            let mut order = Vec::new();
            for (_, s, _, _) in list.iter() {
                if !order.contains(&&s.reading) {
                    order.push(&s.reading)
                }
            }
            let shape = |s: &UnitReading| {
                s.factors
                    .iter()
                    .map(|(id, power)| (self.data.units.get(id).map(|u| &u.dimension), *power))
                    .collect::<Vec<_>>()
            };
            for (_, s, _, _) in list.iter().rev().filter(|entry| entry.3) {
                let measure = shape(&s.reading);
                if let Some(index) = order.iter().position(|other| shape(other) == measure) {
                    order.retain(|r| **r != s.reading);
                    order.insert(index.min(order.len()), &s.reading);
                }
            }
            let mut best = None;
            for &(i, s, exact, _) in list.iter() {
                if s.fallback && native.contains(&(&s.reading, s.written_before)) {
                    continue;
                }
                let rank = order.iter().position(|r| **r == s.reading);
                let hints = language
                    .and_then(|lang| weights.get(lang))
                    .copied()
                    .unwrap_or(1.)
                    * if exact { 1. } else { 0.5 }
                    * if s.unlikely { 0.25 } else { 1. };
                let uses = q.uses(&Reading::Unit(s.reading.clone()));
                let weighted = score(rank, uses) * hints;
                if best.is_none_or(|(value, _)| weighted > value) {
                    best = Some((weighted, &s.reading));
                }
                results.push((i, weighted, score(rank, 0.) * hints));
            }
            if let (Some(language), Some((_, reading))) = (language, best) {
                primary(language, reading);
            }
        }
        results.sort_by(|a, b| b.1.total_cmp(&a.1));
        let mut seen = BTreeSet::new();
        results.retain(|(i, _, _)| {
            self.data
                .spellings
                .get(*i)
                .is_some_and(|s| seen.insert((&s.reading, s.written_before)))
        });
        results
    }
}

impl Query {
    pub(crate) fn uses(&self, reading: &Reading) -> f64 {
        if self.seen.iter().any(|choice| &choice.reading == reading) {
            crate::weights::SAVED_READING
        } else {
            self.preferred.get(reading).copied().unwrap_or_default()
        }
    }
}
