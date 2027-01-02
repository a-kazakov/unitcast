//! A button is an edit to the query. Offer it only if parsing the edited
//! text selects the intended unit and leaves the original amount intact.
use crate::{
    Engine, Error, Kind, Reason, Request, Response, UnitWord, preferences::usual,
    session::calculable,
};
use std::collections::{BTreeMap, BTreeSet};
use std::sync::{
    Arc, Mutex,
    atomic::{AtomicBool, Ordering},
};
use unitcast_catalog::{Catalog, Factor, Language};
use unitcast_converter::Preferences;
use unitcast_evaluator::{Amount, Evaluation, factors};
use unitcast_number::One;
use unitcast_parser::{Expr, Node, Query, Target, UnitPlace, UnitSpelling};
use unitcast_parser::{LocaleData, Reading, Span, ZoneResolver, arrow_in};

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
        before: &str,
        mut understood: impl FnMut(&str) -> bool,
    ) -> Option<UnitWord> {
        let spellings = || {
            [true, false]
                .into_iter()
                .map(|short| self.unit_text(self.typed(), unit, UnitPlace::After(None), short))
                .chain(std::iter::once_with(|| self.spellings(self.typed(), unit)).flatten())
        };
        // After a number a bare unit would count that number. An arrow ends the amount before it.
        let after_arrow =
            spellings().map(|word| format!("{} {word}", arrow_in(&format!("{before} {word}"))));
        let mut seen = BTreeSet::new();
        let text = spellings()
            .chain(after_arrow)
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
        self.word_for(key, &unit, "1", |word| {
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
        self.word_for(key, unit, text, |word| {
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

    /// The other units of the amount in `tree`, as they can follow `text`.
    fn targets(
        &self,
        q: &Query,
        p: &Preferences,
        tree: &Node,
        amount: &Amount,
        response: &Response,
    ) -> Vec<UnitWord> {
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
        // Fill remaining space with direct conversions of the same dimension.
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

    /// Where the part of a text begins that gives it its `error`. All words of an amount and of a
    /// target that does not fit are marked, and what is before the target still has a meaning.
    fn unread(&self, q: &Query, r: &Request, error: &Error) -> usize {
        let eval = self.evaluator(r);
        let mut part = q.clone();
        let mut failure = |end: usize| -> Option<Reason> {
            let text = Span { start: 0, end }.text(&q.text);
            text.unwrap_or_default().clone_into(&mut part.text);
            let parsed = self.parser.analyze(&part);
            match parsed.and_then(|analysis| calculable(&analysis, &eval)) {
                Ok(parsed) => eval.evaluate(&parsed.tree).err().map(|e| e.reason.into()),
                Err(e) => Some(e.reason.into()),
            }
        };
        // An error can mark an amount that has a meaning without the words after it.
        let mut words = error.span;
        let readable = failure(words.end).is_none();
        if readable {
            words.start = words.end;
            words.end = q.text.encode_utf16().count();
        }
        let starts = self.parser.word_starts(&q.text, words);
        let later = starts.get(1..).unwrap_or_default();
        let first = later.partition_point(|start| match failure(*start) {
            Some(reason) => !readable && reason != error.reason,
            None => true,
        });
        starts.get(first).copied().unwrap_or(words.start)
    }

    /// The row of the text before `end`, and that row as it can follow the whole text: after a
    /// word for a conversion, as in `5 km to`, the amount before it still waits for its target.
    fn before(&self, q: &Query, r: &Request, end: usize) -> (Vec<UnitWord>, Vec<UnitWord>) {
        let Some(text) = Span { start: 0, end }
            .text(&q.text)
            .filter(|s| s.len() < q.text.len())
        else {
            return Default::default();
        };
        let (before, tree) = self.read(text, r);
        let after = tree
            .filter(|_| before.answers.iter().all(|a| a.kind != Kind::Number))
            .map(|tree| self.introduced(q, &tree, &before.buttons))
            .unwrap_or_default();
        (before.buttons, after)
    }

    /// The `words` that convert the amount in `tree` when they follow the whole text. If the first
    /// one does not, the text does not end in a conversion word.
    fn introduced(&self, q: &Query, tree: &Node, words: &[UnitWord]) -> Vec<UnitWord> {
        let mut edited = q.clone();
        let mut after = words.iter().map(|word| {
            let unit = self.catalog.expression(&word.key)?;
            self.after_amount(&word.key, &unit, tree, &q.text, &mut edited)
        });
        let Some(first) = after.next().flatten() else {
            return vec![];
        };
        std::iter::once(first).chain(after.flatten()).collect()
    }

    /// The units that may follow a text. They depend on the text and the request only.
    pub(crate) fn buttons(
        &self,
        q: &Query,
        p: &Preferences,
        r: &Request,
        tree: Option<&Node>,
        evaluation: Option<&Evaluation>,
        response: &Response,
    ) -> Vec<UnitWord> {
        let kind = response.answers.first().map(|a| a.kind);
        if let (Some(tree), Some(Evaluation::Amount(amount))) = (tree, evaluation)
            && kind.is_some_and(|kind| kind != Kind::Number)
        {
            let Expr::Convert(_, Target::Unit(target), _) = &tree.kind else {
                return if amount.target.is_some() {
                    vec![]
                } else {
                    self.targets(q, p, tree, amount, response)
                };
            };
            // A unit can be a word for a conversion too, as in `5 km in`.
            let end = q.text.trim_end().encode_utf16().count();
            return target
                .iter()
                .map(|factor| factor.span)
                .find(|span| span.end == end)
                .filter(|span| {
                    let word = span.text(&q.text);
                    word.is_some_and(|word| self.parser.introduces_target(word))
                })
                .map_or_else(Vec::new, |span| self.before(q, r, span.start).1);
        }
        if kind.is_some_and(|kind| kind != Kind::Number) {
            return vec![];
        }
        let text = q.text.trim_end();
        let digits = text.strip_suffix(['.', ',']).unwrap_or(text);
        if let Some(error) = &response.error
            && !digits.ends_with(|c: char| c.is_ascii_digit())
            && let start @ 1.. = self.unread(q, r, error)
        {
            let (before, after) = self.before(q, r, start);
            return if after.is_empty() { before } else { after };
        }
        if let Ok(previous) = self.words.previous.lock()
            && let Some(last) = previous.as_ref().filter(|last| last.matches(q, p))
            && let Some(words) = &last.words
        {
            return words.clone();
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
        words
    }
}

#[cfg(test)]
#[path = "../tests/support/catalog_buttons.rs"]
mod tests;
