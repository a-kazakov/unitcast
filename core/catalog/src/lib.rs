#![forbid(unsafe_code)]
//! Immutable unit definitions, spellings and localized text. Only grammar
//! metadata crosses into the parser. Sizes and rates stay on this side.
mod scales;
mod units;
pub use scales::*;
pub use units::*;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Error {
    MalformedTable,
    UnknownUnit,
    UnknownLanguage,
}

type Result<T> = std::result::Result<T, Error>;
use Error::MalformedTable;

fn lines(text: &str) -> impl Iterator<Item = &str> {
    text.lines()
        .filter(|line| !line.trim().is_empty() && !line.starts_with('#'))
}

fn list(text: &str) -> impl Iterator<Item = &str> {
    text.split(',').map(str::trim).filter(|s| !s.is_empty())
}
mod names;
mod plural;
mod spellings;
mod words;
pub use names::{Language, SetStyle};
pub use words::*;

mod places;
pub use places::{BundledZones, place_key, universal_zone};

/// Thresholds and multipliers from the catalog's numeric policy table.
pub mod policy {
    include!(concat!(env!("OUT_DIR"), "/policy.rs"));
}
