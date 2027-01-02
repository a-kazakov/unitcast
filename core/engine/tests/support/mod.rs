#![allow(clippy::unwrap_used)]
use unitcast::*;
use unitcast_catalog::locale_of;
use unitcast_evaluator::Evaluator;
use unitcast_parser::{Target, Tree};

/// A query with the chosen lengths of its units, as it is printed.
#[allow(dead_code)]
pub fn with_lengths(eval: &Evaluator<'_>, tree: &Tree) -> Tree {
    let mut shown = tree.clone();
    shown.value = eval.with_lengths(&tree.value);
    for units in shown.target.iter_mut().flat_map(Target::units_mut) {
        eval.mark(units);
    }
    shown
}

pub use crate::engines::engine;

/// For tests of anything else: most of the time of many answers goes into the buttons.
#[allow(dead_code)]
pub fn request_without_buttons(language: &str) -> Request {
    Request {
        buttons: false,
        ..request(language)
    }
}

pub fn request(language: &str) -> Request {
    Request::new(
        locale_of(language).unwrap(),
        "2026-12-30T05:36:00Z".parse().unwrap(),
        "America/Los_Angeles",
        Rates::parse(include_str!("../../../data/corpus/rates-usd.json")).unwrap(),
    )
}
