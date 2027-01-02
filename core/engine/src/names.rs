//! The printed query doubles as an editable expression. When a reader's
//! preferences give a full name a different meaning, try another spelling
//! and verify the meaning of the whole printed expression.
use super::{
    Engine,
    preferences::usual,
    session::{Session, written},
};
use unitcast_catalog::Language;
use unitcast_evaluator::{Evaluator, factors};
use unitcast_parser::{ParsedLine, PrintedWords, Query, Reading, Target, Tree, UnitPlace};

/// The units of a target can have variable lengths too.
pub(crate) fn with_lengths(eval: &Evaluator<'_>, tree: &Tree) -> Tree {
    let mut target = tree.target.clone();
    for units in target.iter_mut().flat_map(Target::units_mut) {
        eval.mark(units);
    }
    Tree {
        span: tree.span,
        value: eval.with_lengths(&tree.value),
        target,
    }
}

impl Session<'_> {
    pub fn line(&self, tree: &Tree) -> ParsedLine {
        let shown = with_lengths(&self.eval, tree);
        let engine = self.engine;
        let print = |words: &dyn PrintedWords| engine.parser.print(&shown, &self.q.locale, words);
        let plain = print(&*engine.shown);
        if written(&shown).is_empty() {
            return plain;
        }
        let mut typed = self.q.clone();
        typed.choices.clear();
        typed.seen.clear();
        let same = |text: &str| {
            let mut q = typed.clone();
            q.text = text.to_owned();
            engine
                .parser
                .parse(&q)
                .is_ok_and(|p| with_lengths(&self.eval, &p.tree).same_meaning(&shown))
        };
        if same(&plain.text) {
            return plain;
        }
        let mut names = Names {
            engine,
            language: &engine.shown,
            q: typed.clone(),
            style: Style::Preferred,
        };
        let clear = print(&names);
        if clear.text != plain.text && same(&clear.text) {
            return clear;
        }
        names.q.preferred.clear();
        names.q.local.clear();
        names.q.languages.clear();
        names.q.locale.region.clear();
        for style in [Style::Common, Style::Unique] {
            names.style = style;
            let alternative = print(&names);
            if alternative.text != plain.text
                && alternative.text != clear.text
                && same(&alternative.text)
            {
                return alternative;
            }
        }
        clear
    }
}

#[derive(Clone, Copy, PartialEq)]
enum Style {
    Preferred,
    Common,
    Unique,
}

struct Names<'a> {
    engine: &'a Engine,
    language: &'a Language,
    q: Query,
    style: Style,
}

impl Names<'_> {
    fn matches(&self, id: &str, name: &str, unique: bool) -> Option<bool> {
        let mut q = self.q.clone();
        q.text = format!("1 {name}");
        let parsed = self.engine.parser.parse(&q).ok()?;
        let catalog = &self.engine.catalog;
        let wanted = catalog.unit(id)?.usual_id();
        let units = written(&parsed.tree);
        let right = matches!(units.as_slice(),[unit] if usual(catalog,&factors(unit))==wanted);
        Some(
            right
                && (!unique
                    || parsed.ambiguous_words.iter().flat_map(|w| &w.options).all(
                        |r| matches!(r,Reading::Unit(u) if usual(catalog,&u.factors)==wanted),
                    )),
        )
    }
}

impl PrintedWords for Names<'_> {
    fn name_of(&self, id: &str, place: UnitPlace<'_>) -> String {
        let name = self.language.name_of(id, place);
        if self.matches(id, &name, self.style != Style::Preferred) != Some(false) {
            return name;
        }
        let mut spellings = self.engine.spellings(self.language, &[(id.to_owned(), 1)]);
        if self.style != Style::Preferred {
            let symbol = self.language.symbol_of(id, UnitPlace::After(None));
            spellings.sort_by_key(|s| *s != symbol);
        }
        spellings
            .into_iter()
            .filter(|s| s != &name)
            .find(|s| self.matches(id, s, self.style == Style::Unique) == Some(true))
            .unwrap_or(name)
    }
    fn text_of(&self, id: &str, place: UnitPlace<'_>) -> String {
        let name = self.name_of(id, place);
        if let Some(length) = self.length_of(id) {
            format!("{name} ({length})")
        } else {
            name
        }
    }
    fn length_of(&self, id: &str) -> Option<String> {
        self.language.length_of(id)
    }
    fn date(&self, y: i32, m: i32, d: i32) -> String {
        self.language.date(y, m, d)
    }
    fn time(&self, digits: &str, before: bool) -> String {
        self.language.time(digits, before)
    }
    fn moment(&self, date: &str, time: &str) -> String {
        self.language.moment(date, time)
    }
    fn percent(&self) -> &str {
        self.language.percent()
    }
    fn temporal(&self) -> unitcast_parser::TemporalWords<'_> {
        self.language.temporal()
    }
    fn timestamp(&self) -> &str {
        self.language.timestamp()
    }
    fn number_base(&self) -> &str {
        self.language.number_base()
    }
}
