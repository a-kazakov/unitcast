use super::{
    Answer,
    preferences::signed,
    render::Render,
    session::{Session, target_units},
};
use std::collections::{BTreeMap, BTreeSet};
use unitcast_converter::{Expression, Preferences};
use unitcast_evaluator::{Evaluation, factors};
use unitcast_number::{One, integer};
use unitcast_parser::{
    AmbiguousWord, Expr, Node, ParsedLine, PrintedWords, Reading, ReadingChoice, Target,
    UnitFactor, UnitPlace,
};

pub(crate) struct Alternative {
    choices: Vec<ReadingChoice>,
    tree: Node,
    result: Evaluation,
    symbols: Vec<String>,
}

impl Session<'_> {
    // For alternatives with the same dimension the source, prefix count
    // and power are invariant. Keep those parts and avoid repeating the
    // grammar search. A different dimension requires a new parse.
    fn exchanged(&self, choices: &[ReadingChoice]) -> Option<Node> {
        let mut tree = self.parsed.tree.clone();
        let Expr::Convert(_, t, _) = &mut tree.kind else {
            return None;
        };
        for (choice, word) in choices.iter().zip(&self.target) {
            if word.selected == choice.reading {
                continue;
            }
            let (Reading::Unit(old), Reading::Unit(new)) = (&word.selected, &choice.reading) else {
                return None;
            };
            let catalog = &self.engine.catalog;
            if old.count != new.count
                || catalog.dimension(&old.factors)? != catalog.dimension(&new.factors)?
            {
                return None;
            }
            let replace = |u: &mut Vec<UnitFactor>| -> Option<()> {
                let i = u.iter().position(|f| f.span == choice.span)?;
                let original = u.get(i)?;
                let sign = original.exponent.checked_div(old.factors.first()?.1)?;
                let changed = new
                    .factors
                    .iter()
                    .map(|(id, p)| {
                        Some(UnitFactor {
                            id: id.clone(),
                            exponent: p.checked_mul(sign)?,
                            count: original.count.clone(),
                            span: choice.span,
                            open: false,
                            stated: false,
                        })
                    })
                    .collect::<Option<Vec<_>>>()?;
                let next = u
                    .iter()
                    .take(i)
                    .cloned()
                    .chain(changed)
                    .chain(u.iter().skip(i).filter(|f| f.span != choice.span).cloned())
                    .collect();
                *u = next;
                Some(())
            };
            match t {
                Target::Unit(u) => replace(u)?,
                Target::Units(us) if self.usual(&word.selected) == self.usual(&choice.reading) => {
                    for unit in us {
                        if unit.iter().any(|f| f.span == choice.span) {
                            replace(unit)?
                        }
                    }
                }
                _ => return None,
            }
        }
        Some(tree)
    }

    fn meaning(&self, choices: &[ReadingChoice]) -> Option<Node> {
        let tree = &self.parsed.tree;
        if let Some(other) = self.exchanged(choices) {
            return Some(other);
        }
        let selected = self
            .source
            .iter()
            .map(|w| ReadingChoice {
                span: w.span,
                reading: w.selected.clone(),
            })
            .chain(choices.iter().cloned())
            .collect();
        let parsed = self
            .analysis
            .with_matching_choices(selected, |tree| self.eval.evaluate(tree).is_ok())
            .ok()?;
        if let Some(place) = tree.destination() {
            return (parsed.tree.destination()?.source == place.source).then_some(parsed.tree);
        }
        let (Expr::Convert(source, ..), Expr::Convert(other, ..)) = (&tree.kind, &parsed.tree.kind)
        else {
            return None;
        };
        source.same_meaning(other).then_some(parsed.tree)
    }

    pub fn targets(&self) -> Vec<Alternative> {
        if self.target.is_empty() {
            return vec![];
        }
        // Vary one target at a time, in rank order. Do not build the
        // Cartesian product of all month lengths and all year lengths.
        let usual: Vec<_> = self
            .target
            .iter()
            .map(|w| ReadingChoice {
                span: w.span,
                reading: w.selected.clone(),
            })
            .collect();
        let mut others: Vec<_> = self
            .target
            .iter()
            .enumerate()
            .flat_map(|(place, word)| {
                word.options
                    .iter()
                    .filter(|r| **r != word.selected)
                    .enumerate()
                    .map(move |(rank, reading)| (rank, place, reading))
            })
            .collect();
        others.sort_by_key(|(rank, _, _)| *rank);
        let combinations = std::iter::once(usual.clone())
            .chain(others.into_iter().filter_map(|(_, place, reading)| {
                let mut picks = usual.clone();
                picks.get_mut(place)?.reading = reading.clone();
                Some(picks)
            }))
            .take(128);
        // A conventional set resolves its members together. Replacing
        // just one member must not turn it into an unrelated list.
        let set = |t: &Target| {
            let Target::Units(units) = t else { return None };
            let keys = units
                .iter()
                .map(|u| unitcast_catalog::key(&factors(u)))
                .collect::<Vec<_>>();
            self.engine.catalog.unit_set_of(&keys)
        };
        let selected_set = match &self.parsed.tree.kind {
            Expr::Convert(_, target, _) => set(target),
            _ => None,
        };
        let mut all = Vec::<Alternative>::new();
        for choices in combinations {
            if self.q.is_cancelled() {
                break;
            }
            let Some(tree) = self.meaning(&choices) else {
                continue;
            };
            let zones = |c: &ReadingChoice| matches!(c.reading, Reading::Zone(_));
            if all.iter().any(|a| {
                a.tree.same_meaning(&tree)
                    && a.choices
                        .iter()
                        .filter(|c| zones(c))
                        .eq(choices.iter().filter(|c| zones(c)))
            }) {
                continue;
            }
            let Ok(result) = self.eval.evaluate(&tree) else {
                continue;
            };
            if let Some(t @ Target::Units(_)) = tree.target()
                && selected_set.is_some()
                && set(t) != selected_set
            {
                continue;
            }
            let symbols = tree
                .target()
                .into_iter()
                .flat_map(target_units)
                .map(|u| {
                    self.engine.unit_text(
                        &self.engine.shown,
                        &factors(u),
                        UnitPlace::After(None),
                        true,
                    )
                })
                .collect();
            all.push(Alternative {
                choices,
                tree,
                result,
                symbols,
            });
        }
        all
    }

    pub(crate) fn rename(&self, line: &ParsedLine, word: &AmbiguousWord) -> ParsedLine {
        let factor = self
            .parsed
            .tree
            .target()
            .into_iter()
            .flat_map(target_units)
            .flatten()
            .find(|f| f.span == word.span);
        let power = match (&word.selected, factor) {
            (Reading::Unit(u), Some(f)) => u
                .factors
                .first()
                .and_then(|(_, e)| f.exponent.checked_div(*e))
                .map(i32::unsigned_abs)
                .unwrap_or(1),
            _ => 1,
        };
        let mut name = word.span.text(&self.q.text).unwrap_or_default().to_owned();
        if word.options.iter().all(|r| matches!(r, Reading::Zone(_))) {
            let names = word
                .options
                .iter()
                .map(|r| self.name(r, false))
                .collect::<Vec<_>>();
            let mut prefix = names.first().cloned().unwrap_or_default();
            for n in &names {
                while !n.starts_with(&prefix) {
                    prefix.pop();
                }
            }
            let common = prefix.trim_end_matches(|c: char| !c.is_alphanumeric());
            if !common.is_empty()
                && names.iter().all(|n| {
                    !n.strip_prefix(common)
                        .and_then(|s| s.chars().next())
                        .is_some_and(char::is_alphanumeric)
                })
            {
                name = common.into()
            }
        }
        if let Some(f) = factor
            && !f.count.is_one()
        {
            name = format!("{} {name}", f.count)
        }
        line.renamed(word.span, &name, power)
    }

    fn named(&self, text: &str, r: &Reading) -> bool {
        let Reading::Unit(u) = r else { return false };
        if u.factors
            .iter()
            .any(|(id, _)| self.engine.shown.length_of(id).is_some())
        {
            return false;
        }
        [
            UnitPlace::After(None),
            UnitPlace::After(Some(&integer(1))),
            UnitPlace::Each,
        ]
        .into_iter()
        .any(|place| {
            text.contains(
                &self
                    .engine
                    .unit_text(&self.engine.shown, &u.factors, place, false),
            )
        })
    }

    // A target with several possible units retains its spelling on
    // the main line and in every formula in a source menu.
    pub fn variable_names(&self, targets: &[Alternative]) -> Vec<&AmbiguousWord> {
        self.target
            .iter()
            .enumerate()
            .filter_map(|(i, word)| {
                let mut variants = targets
                    .iter()
                    .filter_map(|a| a.choices.get(i))
                    .map(|choice| self.usual(&choice.reading));
                let first = variants.next()?;
                variants.any(|r| r != first).then_some(*word)
            })
            .collect()
    }

    pub fn alternatives(
        &self,
        targets: &[Alternative],
        inputs: &[Expression],
        prefs: &Preferences,
    ) -> Vec<Answer> {
        let mut open = BTreeSet::new();
        for (i, w) in self.target.iter().enumerate() {
            let choices = targets
                .iter()
                .filter_map(|a| a.choices.get(i))
                .map(|c| &c.reading)
                .collect::<BTreeSet<_>>();
            if choices.len() > 1 {
                open.insert(w.span);
            }
        }
        let targets = if open.len() > 1 {
            targets.get(..self.request.count.max(1)).unwrap_or(targets)
        } else {
            targets
        };
        let mut counts = BTreeMap::new();
        for a in targets {
            let count = counts.entry(&a.symbols).or_insert(0u32);
            *count = count.saturating_add(1);
        }
        targets
            .iter()
            .filter_map(|a| {
                let mut answer = Render::new(self.engine, self.request, &a.tree, inputs)
                    .forms(&a.result, &self.q.text, &self.eval, prefs)?
                    .into_iter()
                    .next()?;
                let shared = counts.get(&a.symbols).is_some_and(|n| *n > 1);
                let mut names = vec![];
                for c in &a.choices {
                    answer.units.extend(signed(&c.reading));
                    if !open.contains(&c.span)
                        || (!shared && matches!(c.reading, Reading::Unit(_)))
                        || self.named(&answer.text, &c.reading)
                    {
                        continue;
                    }
                    // A connector can replace part of a mixed target.
                    // Name the actual destination of that interpretation.
                    let name = if matches!(c.reading, Reading::Word(_)) {
                        target_units(a.tree.target()?)
                            .into_iter()
                            .map(|unit| {
                                self.engine.unit_text(
                                    &self.engine.shown,
                                    &factors(unit),
                                    UnitPlace::After(None),
                                    false,
                                )
                            })
                            .collect::<Vec<_>>()
                            .join(" + ")
                    } else {
                        self.name(&c.reading, false)
                    };
                    if !names.contains(&name) && !answer.text.contains(&name) {
                        names.push(name)
                    }
                }
                // Replace a single-answer duration hint. Only rows
                // sharing a symbol still need that hint here.
                answer.annotate(&names.join("; "));
                Some(answer)
            })
            .collect()
    }
}
