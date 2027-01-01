use crate::{Constant, Fraction, Function, UnitReading};
use jiff::civil::{Date, DateTime, Time};
use std::collections::BTreeSet;
use unitcast_number::BigInt;

/// Half-open range in UTF-16 code units, also used by saved reading choices.
#[derive(Clone, Copy, Debug, Default, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Span {
    pub start: usize,
    pub end: usize,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Node {
    pub span: Span,
    pub kind: Expr,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Expr {
    Number(Fraction, Option<String>),
    Constant(Constant),
    Quantity(Box<Node>, Vec<UnitFactor>),
    PerUnit(Box<Node>, Vec<UnitFactor>),
    Negate(Box<Node>),
    Percent(Box<Node>),
    Factorial(Box<Node>, u32),
    Binary(Operator, Box<Node>, Box<Node>),
    Call(Function, Vec<Node>, Option<UnitFactor>),
    Date(Date),
    Time(Time, Option<NamedZone>),
    Moment(DateTime, NamedZone),
    Timestamp(Box<Node>),
    /// The last field says whether an enclosing operation needs just the number.
    Convert(Box<Node>, Target, bool),
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct UnitFactor {
    pub id: String,
    pub exponent: i32,
    pub count: BigInt,
    pub span: Span,
    pub open: bool,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct NamedZone {
    pub id: String,
    pub name: String,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum Target {
    Unit(Vec<UnitFactor>),
    Units(Vec<Vec<UnitFactor>>),
    Zone(NamedZone),
    Percent,
    NumberBase(u32),
    Timestamp,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub enum Operator {
    Add,
    Subtract,
    Multiply,
    Divide,
    Power,
}
#[derive(Clone, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub enum Reading {
    Unit(UnitReading),
    Word(String),
    Zone(String),
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct AmbiguousWord {
    pub span: Span,
    pub selected: Reading,
    pub options: Vec<Reading>,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Parsed {
    pub tree: Node,
    pub ambiguous_words: Vec<AmbiguousWord>,
    pub languages: BTreeSet<String>,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct ParseError {
    pub span: Span,
    pub reason: Reason,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Reason {
    UnknownWord,
    InvalidNumber,
    MissingOperator,
    Incomplete,
    Syntax,
    IncompatibleUnits,
    TooComplex,
}
#[derive(Clone, Debug, Default, PartialEq, Eq)]
pub struct ParsedLine {
    pub text: String,
    pub segments: Vec<Segment>,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Segment {
    pub printed: Span,
    pub source: Span,
}
