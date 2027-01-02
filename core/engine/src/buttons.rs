//! A button is an edit to the query. Offer it only if parsing the edited
//! text selects the intended unit and leaves the original amount intact.
use crate::{Engine, Kind, Response, UnitWord, preferences::usual};
use std::collections::{BTreeMap, BTreeSet};
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicBool, Ordering},
};
use unitcast_catalog::{Catalog, Factor, Language};
use unitcast_converter::Preferences;
use unitcast_evaluator::{Evaluation, factors};
use unitcast_number::One;
use unitcast_parser::{Expr, Node, Query, Target, UnitPlace, UnitSpelling};
use unitcast_parser::{LocaleData, Reading, ZoneResolver};

const ROW_SIZE: usize = 24;

/// Store indices into the parser's immutable spellings, preserving table order.
/// Only names that have another version of the same dimension need reparsing.
pub(super) struct ButtonWords {
    /// By language, then by unit: buttons have the typed one, the printed query the shown one.
    spellings: BTreeMap<String, BTreeMap<String, Vec<usize>>>,
    shared: Vec<(String, String)>,
    previous: Mutex<Option<Previous>>,
}

/// At most one preference snapshot per engine. Never hold a lock while
/// parsing or calling into the platform. Text and individual picks are not
/// inputs to an isolated button word and are never retained here.
struct Previous {
    locale: LocaleData,
    preferred: BTreeMap<Reading, f64>,
    local: BTreeSet<Reading>,
    languages: BTreeMap<String, f64>,
    uses: Vec<(String, f64)>,
    local_keys: BTreeSet<String>,
    versions: BTreeMap<String, String>,
    starters: Vec<String>,
    words: Option<Vec<UnitWord>>,
}

impl Previous {
    fn matches(&self, q: &Query, p: &Preferences) -> bool {
        self.locale == q.locale
            && self.preferred == q.preferred
            && self.local == q.local
            && self.languages == q.languages
            && self.uses == p.uses
            && self.local_keys == p.local
    }
}

/// A spelling may double as a calendar word. If the parser consults the
/// caller's zone rules, the result cannot be reused across times or zones.
struct ZoneUse {
    resolver: Arc<dyn ZoneResolver>,
    read: AtomicBool,
}

impl ZoneUse {
    // A cancelled parse can leave an incomplete set of versions or buttons.
    fn reusable(&self, q: &Query) -> bool {
        !self.read.load(Ordering::Relaxed) && !q.is_cancelled()
    }
}

impl ZoneResolver for ZoneUse {
    fn resolve(&self, id: &str) -> Option<jiff::tz::TimeZone> {
        self.read.store(true, Ordering::Relaxed);
        self.resolver.resolve(id)
    }
}

impl ButtonWords {
    pub(super) fn new(
        catalog: &Catalog,
        typed: &Language,
        shown: &str,
        rows: &[UnitSpelling],
    ) -> Self {
        let mut spellings = BTreeMap::<String, BTreeMap<String, Vec<usize>>>::new();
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
            if let Some(language) = row.language.as_deref()
                && (language == typed.code || language == shown)
                && row.written_after
                && !row.unlikely
                && !row.part
                && *power == 1
                && row.reading.count.is_one()
            {
                spellings
                    .entry(language.to_owned())
                    .or_default()
                    .entry(id.clone())
                    .or_default()
                    .push(index);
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
        Self {
            spellings,
            shared,
            previous: Mutex::default(),
        }
    }
}

fn without_choices(query: &Query) -> (Query, Arc<ZoneUse>) {
    let zones = Arc::new(ZoneUse {
        resolver: query.zones.clone(),
        read: AtomicBool::new(false),
    });
    let mut q = query.clone();
    q.zones = zones.clone();
    q.choices.clear();
    q.seen.clear();
    (q, zones)
}

impl Engine {
    pub(crate) fn spellings(&self, language: &Language, unit: &[Factor]) -> Vec<String> {
        let [(id, 1)] = unit else { return vec![] };
        self.words
            .spellings
            .get(language.code)
            .and_then(|units| units.get(id))
            .into_iter()
            .flatten()
            .filter_map(|&index| self.parser.data.spellings.get(index))
            .map(|row| row.text.clone())
            .collect()
    }

    /// The region and prior uses can change which version a plain name means.
    /// Picks in the original text do not apply to an isolated word.
    pub(crate) fn versions(&self, query: &Query, prefs: &mut Preferences) {
        if let Ok(previous) = self.words.previous.lock()
            && let Some(last) = previous.as_ref().filter(|last| last.matches(query, prefs))
        {
            prefs.versions.clone_from(&last.versions);
            return;
        }
        let (mut q, zones) = without_choices(query);
        for (id, word) in &self.words.shared {
            if q.is_cancelled() {
                return;
            }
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
        if zones.reusable(&q) {
            let snapshot = Previous {
                locale: q.locale,
                preferred: q.preferred,
                local: q.local,
                languages: q.languages,
                uses: prefs.uses.clone(),
                local_keys: prefs.local.clone(),
                versions: prefs.versions.clone(),
                starters: self
                    .families
                    .starters(&self.catalog, &query.locale.region, prefs),
                words: None,
            };
            if let Ok(mut previous) = self.words.previous.lock() {
                *previous = Some(snapshot);
            }
        }
    }

    fn starters(&self, q: &Query, p: &Preferences) -> Vec<String> {
        if let Ok(previous) = self.words.previous.lock()
            && let Some(last) = previous.as_ref().filter(|last| last.matches(q, p))
        {
            return last.starters.clone();
        }
        self.families.starters(&self.catalog, &q.locale.region, p)
    }

    fn word_for(
        &self,
        key: &str,
        unit: &[Factor],
        mut understood: impl FnMut(&str) -> bool,
    ) -> Option<UnitWord> {
        let symbol = self.unit_text(self.typed(), unit, UnitPlace::After(None), true);
        let mut seen = BTreeSet::new();
        let text = std::iter::once(symbol)
            .chain(std::iter::once_with(|| {
                self.unit_text(self.typed(), unit, UnitPlace::After(None), false)
            }))
            .chain(std::iter::once_with(|| self.spellings(self.typed(), unit)).flatten())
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

    pub(super) fn after_number(&self, key: &str, edited: &mut Query) -> Option<UnitWord> {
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

    pub(super) fn after_amount(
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
        if amount.target.is_some() || matches!(tree.kind, Expr::Convert(..)) {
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
        // Only the converter knows which reciprocal destinations apply.
        // Fill remaining space with direct conversions of the same dimension,
        // including named amounts with an empty physical dimension.
        let source = amount.source.as_ref().map(|_| amount.unit());
        let extra = self.starters(q, p).into_iter().filter(|key| {
            self.catalog.expression(key).is_some_and(|u| {
                self.catalog.dimension(&u).as_ref() == Some(&amount.dimension)
                    && unitcast_converter::may_suggest(&self.catalog, source.as_deref(), &u)
            })
        });
        keys.chain(extra)
            .take_while(|_| !q.is_cancelled())
            .filter(|key| seen.insert(key.clone()))
            .filter_map(|key| {
                let unit = self.catalog.expression(&key)?;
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
        if let Ok(previous) = self.words.previous.lock()
            && let Some(last) = previous.as_ref().filter(|last| last.matches(q, p))
            && let Some(words) = &last.words
        {
            return Some(words.clone());
        }
        let (mut edited, zones) = without_choices(q);
        let words = self
            .starters(q, p)
            .into_iter()
            .take_while(|_| !q.is_cancelled())
            .filter_map(|key| self.after_number(&key, &mut edited))
            .take(ROW_SIZE)
            .collect::<Vec<_>>();
        if zones.reusable(&edited)
            && let Ok(mut previous) = self.words.previous.lock()
            && let Some(last) = previous.as_mut().filter(|last| last.matches(q, p))
        {
            last.words = Some(words.clone());
        }
        Some(words)
    }
}

#[cfg(test)]
#[path = "../tests/support/catalog_buttons.rs"]
mod tests;
