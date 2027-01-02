#![forbid(unsafe_code)]
//! Choose display units for an evaluated, canonical amount.
mod families;
mod ranking;
mod split;
mod target;
pub use families::{Families, Form};
pub use ranking::may_suggest;
pub use split::split;
pub use target::Measured;

use std::collections::{BTreeMap, BTreeSet};
use unitcast_catalog::Factor;
use unitcast_number::Fraction;
use unitcast_parser::Dimension;

pub type Expression = Vec<Factor>;

#[derive(Default, Debug)]
pub struct Preferences {
    /// The most recently ranked keys first. Ties preserve that order.
    pub uses: Vec<(String, f64)>,
    pub local: BTreeSet<String>,
    pub versions: BTreeMap<String, String>,
}

pub struct Amount {
    pub value: Fraction,
    pub dimension: Dimension,
    pub source: Option<Expression>,
    pub written: bool,
    pub inputs: Vec<Expression>,
    pub parts: Vec<(String, Fraction)>,
}

#[derive(Clone, Debug)]
pub struct Part {
    pub unit: Expression,
    pub value: Fraction,
}

#[derive(Clone, Debug)]
pub struct Row {
    pub key: String,
    pub parts: Vec<Part>,
    pub negative: bool,
    /// A carry may have changed the value before the last part was printed.
    pub rounded: bool,
    /// All parts of a sum before its last number was rounded.
    pub unrounded: Vec<Part>,
}
