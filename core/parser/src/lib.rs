#![forbid(unsafe_code)]
//! Bounded expression grammar and the contracts that data and rules implement.
use unitcast_policy::parser as weights;
mod data;
mod meaning;
mod tree;

pub use data::*;
pub use tree::*;
pub use unitcast_number::{Constant, Fraction, Function};
mod lexicon;
mod relation;
mod rule;
pub use relation::*;
mod tokens;
pub use lexicon::{ConfigError, Parser};
pub use rule::*;
pub use tokens::{Token, TokenKind, folded_key, is_letter, is_part_of_word, phrase_key};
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
pub use print::arrow_in;
mod questions;
mod requests;
mod search;
pub use search::Analysis;
mod split;
mod temporal;
mod units;
mod words;
