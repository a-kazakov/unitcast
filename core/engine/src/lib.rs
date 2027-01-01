#![forbid(unsafe_code)]

mod rates;
pub use rates::{InvalidRates, Rates};

mod api;
mod preferences;
pub use api::*;
use unitcast_catalog::{Catalog, Language};
pub use unitcast_catalog::{language_code, language_codes, locale_of};
use unitcast_converter::Families;
pub use unitcast_history::{Pick, Scores};
use unitcast_parser::Parser;
pub use unitcast_parser::{DateOrder, LocaleData, Span, ZoneResolver};

pub struct Engine {
    catalog: Catalog,
    parser: Parser,
    shown: Language,
    typed: Language,
    words: buttons::ButtonWords,
    families: Families,
}

impl Engine {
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
        let typed = catalog
            .language(if active.iter().any(|s| s == shown) {
                shown
            } else {
                first
            })
            .map_err(|_| Reason::Internal)?;
        let data = catalog
            .parser_data(&active, shown)
            .map_err(|_| Reason::Internal)?;
        let words = buttons::ButtonWords::new(&catalog, &typed, shown, &data.spellings);
        let parser = Parser::new(data, unitcast_rules::rules()).map_err(|_| Reason::Internal)?;
        let shown = catalog.language(shown).map_err(|_| Reason::Internal)?;
        let families = Families::load(&catalog).ok_or(Reason::Internal)?;
        Ok(Self {
            catalog,
            parser,
            typed,
            words,
            shown,
            families,
        })
    }
}
mod buttons;
mod forms;
mod menus;
mod moments;
mod render;
mod session;
mod targets;
mod names;

#[cfg(test)]
#[path = "../tests/support/habits.rs"]
mod habits;

#[cfg(test)]
#[path = "../tests/support/presentation.rs"]
mod presentation;
