#![forbid(unsafe_code)]

mod rates;
pub use rates::{InvalidRates, Rates};

mod api;
mod preferences;
pub use api::*;
use std::sync::{Arc, OnceLock};
pub use unitcast_catalog::{BundledZones, language_code, language_codes, locale_of};
use unitcast_catalog::{Catalog, Language};
use unitcast_converter::Families;
pub use unitcast_history::{Entry, History, Pick, Scores};
use unitcast_parser::Parser;
pub use unitcast_parser::{Cancellation, DateOrder, LocaleData, Span, ZoneResolver};

pub struct Engine {
    catalog: Arc<Catalog>,
    parser: Parser,
    /// The shown language alone, if the queries have others.
    shown_parser: OnceLock<Option<Box<Parser>>>,
    shown: Arc<Language>,
    /// The first active language, unless it is the shown one.
    other_typed: Option<Box<Language>>,
    words: buttons::ButtonWords,
    families: Families,
}

impl Engine {
    /// How a text is read in the shown language. What an answer looks like
    /// does not depend on the other languages of the queries.
    fn shown_parser(&self) -> Option<&Parser> {
        if let [only] = self.parser.data.languages.as_slice()
            && only.code == self.shown.code
        {
            return Some(&self.parser);
        }
        self.shown_parser
            .get_or_init(|| {
                let codes = [self.shown.code.to_owned()];
                let data = self
                    .catalog
                    .parser_data_for(&codes, self.shown.code, &[&self.shown])
                    .ok()?;
                let parser = Parser::new(data, unitcast_rules::rules()).ok()?;
                Some(Box::new(parser))
            })
            .as_deref()
    }

    /// Whatever helps to write a query uses its first language, even if the
    /// shown one is active too. Only texts and answers follow the shown one.
    fn typed(&self) -> &Language {
        self.other_typed.as_deref().unwrap_or(&self.shown)
    }

    pub fn new(active: Vec<String>, shown: &str) -> Result<Self, Reason> {
        std::panic::catch_unwind(|| Self::load(active, shown)).map_err(|_| Reason::Internal)?
    }
    fn load(mut active: Vec<String>, shown: &str) -> Result<Self, Reason> {
        let mut seen = std::collections::BTreeSet::new();
        active.retain(|code| language_codes().any(|c| code == c) && seen.insert(code.clone()));
        if active.is_empty() {
            active.push(language_codes().next().ok_or(Reason::Internal)?.into());
        }
        let first = active.first().ok_or(Reason::Internal)?;
        let shown = if language_codes().any(|c| shown == c) {
            shown
        } else {
            first
        };
        let catalog = Catalog::load().map_err(|_| Reason::Internal)?;
        let shown = catalog.language(shown).map_err(|_| Reason::Internal)?;
        let other_typed = if first == shown.code {
            None
        } else {
            Some(Box::new(
                catalog.language(first).map_err(|_| Reason::Internal)?,
            ))
        };
        let typed = other_typed.as_deref().unwrap_or(&shown);
        let data = catalog
            .parser_data_for(&active, shown.code, &[typed, &shown])
            .map_err(|_| Reason::Internal)?;
        let words = buttons::ButtonWords::new(&catalog, typed, shown.code, &data.spellings);
        let parser = Parser::new(data, unitcast_rules::rules()).map_err(|_| Reason::Internal)?;
        let families = Families::load(&catalog).ok_or(Reason::Internal)?;
        Ok(Self {
            catalog: Arc::new(catalog),
            parser,
            shown_parser: OnceLock::new(),
            other_typed,
            words,
            shown: Arc::new(shown),
            families,
        })
    }
}
mod buttons;
mod forms;
mod formula;
pub use formula::{FormulaUnit, FormulaWords};
mod menus;
mod moments;
mod names;
mod render;
mod session;
mod symbols;
mod targets;

#[cfg(test)]
#[path = "../tests/support/batches.rs"]
mod batches;

/// The tests here use the same support as those outside, where the engine has this name.
#[cfg(test)]
extern crate self as unitcast;

#[cfg(test)]
#[path = "../tests/support/engines.rs"]
mod engines;

#[cfg(test)]
#[path = "../tests/support/habits.rs"]
mod habits;

#[cfg(test)]
#[path = "../tests/support/presentation.rs"]
mod presentation;

#[cfg(test)]
#[path = "../tests/support/roles.rs"]
mod roles;
