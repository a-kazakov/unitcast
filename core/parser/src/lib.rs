#![forbid(unsafe_code)]
//! Bounded expression grammar and the contracts that data and rules implement.
mod data;
mod meaning;
mod tree;

pub use data::*;
pub use tree::*;
pub use unitcast_number::{Constant, Fraction, Function};
mod lexicon;
mod rule;
mod tokens;
pub use lexicon::{ConfigError, Parser};
pub use rule::*;
pub use tokens::{Token, TokenKind, folded_key, phrase_key};
mod print;
mod grammar;
mod words;
mod search;
mod split;
mod algebra;
mod functions;
mod units;
mod numerals;
mod temporal;
mod calendar;
mod clock;
