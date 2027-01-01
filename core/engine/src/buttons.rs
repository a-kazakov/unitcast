//! A button is an edit to the query. Offer it only if parsing the edited
//! text selects the intended unit and leaves the original amount intact.
use crate::{Engine, Kind, Response, UnitWord, preferences::usual};
use std::collections::{BTreeMap, BTreeSet};
use unitcast_catalog::{Catalog, Factor, Language};
use unitcast_converter::Preferences;
use unitcast_evaluator::{Evaluation, factors};
use unitcast_number::One;
use unitcast_parser::{Expr, Node, Query, Target, UnitPlace, UnitSpelling};

const ROW_SIZE: usize = 24;

/// Store indices into the parser's immutable spellings, preserving table order.
/// Only names that have another version of the same dimension need reparsing.
pub(super) struct ButtonWords {
    spellings: BTreeMap<String, Vec<usize>>,
    shared: Vec<(String, String)>,
}

impl ButtonWords {
    pub(super) fn new(
        catalog: &Catalog,
        typed: &Language,
        shown: &str,
        rows: &[UnitSpelling],
    ) -> Self {
        let mut spellings = BTreeMap::<String, Vec<usize>>::new();
        let mut plain = BTreeMap::<String, Vec<_>>::new();
        for (id, word) in &typed.plain_names {
            if let Some(unit) = catalog.unit(id) {
                plain.entry(word.to_lowercase()).or_default().push(unit);
            }
        }
        let mut shared = BTreeSet::new();
        for (index, row) in rows.iter().enumerate() {
            let [(id, power)] = row.reading.factors.as_slice() else {
                continue;
            };
            if row.language.as_deref() == Some(shown)
                && row.written_after
                && !row.unlikely
                && !row.part
                && *power == 1
                && row.reading.count.is_one()
            {
                spellings.entry(id.clone()).or_default().push(index);
            }
            if let Some(names) = plain.get(&row.text.to_lowercase())
                && let Some(other) = catalog.unit(id)
            {
                for unit in names {
                    if other.usual_id() != unit.id && other.dimension == unit.dimension {
                        shared.insert(&unit.id);
                    }
                }
            }
        }
        let shared = shared
            .into_iter()
            .filter_map(|id| Some((id.clone(), typed.plain_names.get(id)?.clone())))
            .collect();
        Self { spellings, shared }
    }
}

fn without_choices(query: &Query) -> Query {
    let mut q = query.clone();
    q.choices.clear();
    q.seen.clear();
    q
}

impl Engine {
    pub(crate) fn spellings(&self, unit: &[Factor]) -> Vec<String> {
        let [(id, 1)] = unit else { return vec![] };
        self.words
            .spellings
            .get(id)
            .into_iter()
            .flatten()
            .filter_map(|&index| self.parser.data.spellings.get(index))
            .map(|row| row.text.clone())
            .collect()
    }

    /// The region and prior uses can change which version a plain name means.
    /// Picks in the original text do not apply to an isolated word.
    pub(crate) fn versions(&self, query: &Query, prefs: &mut Preferences) {
        let mut q = without_choices(query);
        for (id, word) in &self.words.shared {
            q.text = format!("1 {word}");
            let Ok(parsed) = self.parser.parse(&q) else {
                continue;
            };
            let Expr::Quantity(_, units) = parsed.tree.kind else {
                continue;
            };
            let [factor] = units.as_slice() else { continue };
            if factor.exponent == 1
                && factor.count.is_one()
                && let Some(original) = self.catalog.unit(id)
                && let Some(unit) = self.catalog.unit(&factor.id)
                && unit.usual_id() != id
                && original.dimension == unit.dimension
            {
                prefs
                    .versions
                    .insert(id.clone(), unit.usual_id().to_owned());
            }
        }
    }

    fn word_for(
        &self,
        key: &str,
        unit: &[Factor],
        mut understood: impl FnMut(&str) -> bool,
    ) -> Option<UnitWord> {
        let symbol = self.unit_text(&self.typed, unit, UnitPlace::After(None), true);
        let mut seen = BTreeSet::new();
        let text = std::iter::once(symbol)
            .chain(std::iter::once_with(|| {
                self.unit_text(&self.typed, unit, UnitPlace::After(None), false)
            }))
            .chain(std::iter::once_with(|| self.spellings(unit)).flatten())
            .find(|s| seen.insert(s.clone()) && understood(s))?;
        Some(UnitWord {
            key: key.to_owned(),
            text,
        })
    }

    fn usual_key(&self, key: &str) -> String {
        self.catalog
            .expression(key)
            .filter(|u| !u.is_empty())
            .map_or_else(|| key.to_owned(), |unit| usual(&self.catalog, &unit))
    }

    fn after_number(&self, key: &str, edited: &mut Query) -> Option<UnitWord> {
        let unit = self
            .catalog
            .expression(key)
            .filter(|unit| !unit.is_empty())?;
        self.word_for(key, &unit, |word| {
            edited.text = format!("1 {word}");
            let Ok(parsed) = self.parser.parse(edited) else {
                return false;
            };
            let Expr::Quantity(_, units) = parsed.tree.kind else {
                return false;
            };
            usual(&self.catalog, &factors(&units)) == key
        })
    }

    fn after_amount(
        &self,
        key: &str,
        unit: &[Factor],
        tree: &Node,
        text: &str,
        edited: &mut Query,
    ) -> Option<UnitWord> {
        self.word_for(key, unit, |word| {
            edited.text = format!("{} {word}", text.trim_end());
            let Ok(parsed) = self.parser.parse(edited) else {
                return false;
            };
            let Expr::Convert(value, Target::Unit(target), _) = parsed.tree.kind else {
                return false;
            };
            usual(&self.catalog, &factors(&target)) == key && value.same_meaning(tree)
        })
    }

    fn targets(
        &self,
        q: &Query,
        p: &Preferences,
        tree: &Node,
        evaluation: &Evaluation,
        response: &Response,
    ) -> Vec<UnitWord> {
        let Evaluation::Amount(amount) = evaluation else {
            return vec![];
        };
        if amount.target.is_some()
            || amount.dimension.is_none()
            || matches!(tree.kind, Expr::Convert(..))
        {
            return vec![];
        }
        let mut seen = response
            .units
            .iter()
            .map(|name| self.usual_key(name))
            .collect::<BTreeSet<_>>();
        let keys = response
            .answers
            .iter()
            .filter_map(|a| a.key.as_deref())
            .map(|name| self.usual_key(name));
        let mut edited = q.clone();
        keys.chain(self.families.starters(&self.catalog, &q.locale.region, p))
            .filter(|key| seen.insert(key.clone()))
            .filter_map(|key| {
                let unit = self.catalog.expression(&key)?;
                if self.catalog.dimension(&unit)? != amount.dimension {
                    return None;
                }
                self.after_amount(&key, &unit, tree, &q.text, &mut edited)
            })
            .take(ROW_SIZE)
            .collect()
    }

    pub(crate) fn buttons(
        &self,
        q: &Query,
        p: &Preferences,
        tree: Option<&Node>,
        evaluation: Option<&Evaluation>,
        response: &Response,
    ) -> Option<Vec<UnitWord>> {
        if let Some(first) = response.answers.first() {
            if first.kind != Kind::Number {
                return Some(self.targets(q, p, tree?, evaluation?, response));
            }
        } else {
            let text = q.text.trim_end();
            let digits = text.strip_suffix(['.', ',']).unwrap_or(text);
            if !text.is_empty() && !digits.ends_with(|c: char| c.is_ascii_digit()) {
                return None;
            }
        }
        let mut edited = without_choices(q);
        let words = self
            .families
            .starters(&self.catalog, &q.locale.region, p)
            .into_iter()
            .filter_map(|key| self.after_number(&key, &mut edited))
            .take(ROW_SIZE)
            .collect();
        Some(words)
    }
}

#[cfg(test)]
#[path = "../tests/support/catalog_buttons.rs"]
mod tests;
