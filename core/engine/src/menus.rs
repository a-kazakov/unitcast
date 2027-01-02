//! A source word changes the calculation. Its menu contains the viable
//! readings. Readings in a target are presented separately as answer rows.
use crate::{
    Menu, NamedReading,
    preferences::{code, usual},
    session::Session,
};
use std::collections::{BTreeMap, BTreeSet};
use unitcast_evaluator::units_on_calendar;
use unitcast_number::{One, finite_decimal};
use unitcast_parser::{AmbiguousWord, ParsedLine, PrintedWords, Reading, ReadingChoice, UnitPlace};

impl Session<'_> {
    pub fn usual(&self, reading: &Reading) -> String {
        if let Reading::Unit(u) = reading {
            format!("{}*{}", u.count, usual(&self.engine.catalog, &u.factors))
        } else {
            code(reading)
        }
    }

    pub fn name(&self, reading: &Reading, calendar: bool) -> String {
        let name = match reading {
            // Word choices take their labels from the printed formula.
            Reading::Word(_) => String::new(),
            Reading::Zone(z) => self.engine.parser.data.zones.text_of(z),
            Reading::Unit(u) => {
                let mut name = self.engine.unit_text(
                    &self.engine.shown,
                    &u.factors,
                    UnitPlace::After(None),
                    false,
                );
                if !u.count.is_one()
                    && let Some(n) = finite_decimal(&u.count)
                {
                    name = format!("{n} {name}")
                }
                if calendar {
                    return name;
                }
                if let Some(length) = u
                    .factors
                    .iter()
                    .find_map(|(id, _)| self.engine.shown.length_of(id))
                {
                    if u.factors.len() == 1 {
                        length
                    } else {
                        format!("{name} ({length})")
                    }
                } else {
                    name
                }
            }
        };
        self.q.locale.with_numbers_of(&name, true)
    }

    fn formula(
        &self,
        w: &AmbiguousWord,
        reading: &Reading,
        displayed: Option<&ParsedLine>,
        names: &[&AmbiguousWord],
        lines: &mut BTreeMap<*const unitcast_parser::Node, Option<ParsedLine>>,
    ) -> Option<ParsedLine> {
        if *reading == w.selected {
            return Some(
                displayed
                    .cloned()
                    .unwrap_or_else(|| self.line(&self.parsed.tree)),
            );
        }
        let formula = |tree: &unitcast_parser::Node| {
            self.eval.evaluate(tree).ok()?;
            Some(
                names
                    .iter()
                    .fold(self.line(tree), |line, w| self.rename(&line, w)),
            )
        };
        if let Some(tree) = self.parsed.alternative(w.span, reading) {
            // A consistent reading of repeated words shares a single tree.
            return lines
                .entry(std::ptr::from_ref(tree))
                .or_insert_with(|| formula(tree))
                .clone();
        }
        let mut choices = self.q.choices.clone();
        choices.retain(|c| c.span != w.span);
        choices.push(ReadingChoice {
            span: w.span,
            reading: reading.clone(),
        });
        formula(
            &self
                .analysis
                .with_matching_choices(choices, |tree| self.eval.evaluate(tree).is_ok())
                .ok()?
                .tree,
        )
    }

    pub fn menus(&self, displayed: Option<&ParsedLine>, names: &[&AmbiguousWord]) -> Vec<Menu> {
        if self.source.is_empty() {
            return vec![];
        }
        let mut lines = BTreeMap::new();
        let on_calendar = units_on_calendar(&self.parsed.tree)
            .into_iter()
            .map(|u| u.span)
            .collect::<BTreeSet<_>>();
        self.source
            .iter()
            .take_while(|_| !self.q.is_cancelled())
            .filter_map(|word| {
                let span = word.span;
                let calendar = on_calendar.contains(&span);
                let mut seen = BTreeSet::new();
                let mut options = vec![];
                let mut full = vec![];
                let formulas = word.options.iter().any(|r| matches!(r, Reading::Word(_)));
                let mut pieces = BTreeSet::new();
                let mut clear = true;
                for reading in &word.options {
                    if self.q.is_cancelled() {
                        return None;
                    }
                    if calendar {
                        let key = self.usual(reading);
                        if (*reading != word.selected && key == self.usual(&word.selected))
                            || !seen.insert(key)
                        {
                            continue;
                        }
                    }
                    let mut name = self.name(reading, calendar);
                    if formulas {
                        let Some(line) = self.formula(word, reading, displayed, names, &mut lines)
                        else {
                            continue;
                        };
                        if matches!(reading, Reading::Word(_)) {
                            name = line
                                .segment_of(span)
                                .and_then(|s| s.printed.text(&line.text))
                                .unwrap_or_default()
                                .into();
                        }
                        clear &= !name.is_empty() && pieces.insert(name.clone());
                        full.push(line.text);
                    }
                    options.push(NamedReading {
                        reading: code(reading),
                        name,
                    });
                }
                if !clear {
                    for (item, text) in options.iter_mut().zip(full) {
                        item.name = text
                    }
                }
                (options.len() > 1).then(|| Menu {
                    span,
                    selected: code(&word.selected),
                    options,
                })
            })
            .collect()
    }
}
