//! A source word changes the calculation. Its menu contains the viable
//! readings. Readings in a target are presented separately as answer rows.
use crate::{
    Menu, NamedReading,
    names::with_lengths,
    preferences::{code, usual},
    session::{Session, evaluate},
};
use std::{
    borrow::Cow,
    cell::OnceCell,
    collections::{BTreeMap, BTreeSet},
    rc::Rc,
};
use unitcast_evaluator::units_on_calendar;
use unitcast_number::{One, finite_decimal};
use unitcast_parser::{
    AmbiguousWord, ParsedLine, PrintedWords, Reading, ReadingChoice, Tree, UnitPlace,
};

// Menu entries normally show only a name or a number. Resolve a whole
// formula with round-trip unit names only when those labels collide.
struct Formula<'a> {
    tree: Cow<'a, Tree>,
    short: OnceCell<ParsedLine>,
    full: OnceCell<ParsedLine>,
}

impl<'a> Formula<'a> {
    fn new(tree: Cow<'a, Tree>) -> Self {
        Self {
            tree,
            short: OnceCell::new(),
            full: OnceCell::new(),
        }
    }
}

type Formulas<'a> = BTreeMap<*const Tree, Option<Rc<Formula<'a>>>>;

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

    fn formula<'a>(
        &'a self,
        w: &AmbiguousWord,
        reading: &Reading,
        selected: &Rc<Formula<'a>>,
        alternatives: &mut Formulas<'a>,
    ) -> Option<Rc<Formula<'a>>> {
        if *reading == w.selected {
            return Some(Rc::clone(selected));
        }
        let formula = |tree: Cow<'a, Tree>| {
            evaluate(&self.eval, &tree).ok()?;
            Some(Rc::new(Formula::new(tree)))
        };
        if let Some(tree) = self.parsed.alternative(w.span, reading) {
            return alternatives
                .entry(std::ptr::from_ref(tree))
                .or_insert_with(|| formula(Cow::Borrowed(tree)))
                .clone();
        }
        let mut choices = self.q.choices.clone();
        choices.retain(|c| c.span != w.span);
        choices.push(ReadingChoice {
            span: w.span,
            reading: reading.clone(),
        });
        let parsed = self
            .analysis
            .with_matching_choices(choices, |tree| evaluate(&self.eval, tree).is_ok())
            .ok()?;
        formula(Cow::Owned(parsed.tree))
    }

    pub fn menus(&self, displayed: Option<&ParsedLine>, names: &[&AmbiguousWord]) -> Vec<Menu> {
        if self.source.is_empty() {
            return vec![];
        }
        let selected = Rc::new(Formula {
            full: displayed.cloned().map(OnceCell::from).unwrap_or_default(),
            ..Formula::new(Cow::Borrowed(&self.parsed.tree))
        });
        let mut alternatives = BTreeMap::new();
        let full_text = |formula: &Formula<'_>| {
            formula
                .full
                .get_or_init(|| {
                    names.iter().fold(self.line(&formula.tree), |line, word| {
                        self.rename(&line, word)
                    })
                })
                .text
                .clone()
        };
        let on_calendar = units_on_calendar(&self.parsed.tree.value)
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
                        let Some(formula) =
                            self.formula(word, reading, &selected, &mut alternatives)
                        else {
                            continue;
                        };
                        if matches!(reading, Reading::Word(_)) {
                            let line = formula.full.get().unwrap_or_else(|| {
                                formula.short.get_or_init(|| {
                                    let tree = with_lengths(&self.eval, &formula.tree);
                                    self.engine.parser.print(
                                        &tree,
                                        &self.q.locale,
                                        &*self.engine.shown,
                                    )
                                })
                            });
                            name = line
                                .segment_of(span)
                                .and_then(|s| s.printed.text(&line.text))
                                .unwrap_or_default()
                                .into();
                        }
                        clear &= !name.is_empty() && pieces.insert(name.clone());
                        full.push(formula);
                    }
                    options.push(NamedReading {
                        reading: code(reading),
                        name,
                    });
                }
                if !clear {
                    for (item, formula) in options.iter_mut().zip(full) {
                        item.name = full_text(&formula)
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
