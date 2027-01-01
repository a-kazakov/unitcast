#![forbid(unsafe_code)]
//! Bounded expression grammar and the contracts that data and rules implement.
mod data;
mod meaning;
mod tree;

pub use data::*;
pub use tree::*;
pub use unitcast_number::{Constant, Fraction, Function};
