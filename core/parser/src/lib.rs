#![forbid(unsafe_code)]
//! Bounded expression grammar and the contracts that data and rules implement.
mod weights {
    include!(concat!(env!("OUT_DIR"), "/weights.rs"));
}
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
mod algebra;
mod calendar;
mod clock;
mod day;
mod functions;
mod grammar;
mod interval;
mod numerals;
mod percentage;
mod print;
mod questions;
mod requests;
mod search;
pub use search::Analysis;
mod split;
mod temporal;
mod units;
mod words;
