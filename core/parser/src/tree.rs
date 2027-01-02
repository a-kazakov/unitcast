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
    pub stated: bool,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct NamedZone {
    pub source: Option<Span>,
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
    /// The written phrase is the fallback when the display language lacks this role.
    Rational(String),
    Roman(String),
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
    pub(crate) alternatives: std::collections::BTreeMap<(Span, Reading), std::sync::Arc<Node>>,
}

impl Parsed {
    /// Best complete expression already found for this menu choice.
    pub fn alternative(&self, span: Span, reading: &Reading) -> Option<&Node> {
        self.alternatives
            .get(&(span, reading.clone()))
            .map(AsRef::as_ref)
    }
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
use std::ops::{Add, Neg, Sub};
use unitcast_number::One;
impl Span {
    pub fn union(self, other: Self) -> Self {
        Self {
            start: self.start.min(other.start),
            end: self.end.max(other.end),
        }
    }
    pub fn text(self, source: &str) -> Option<&str> {
        if source.is_ascii() {
            return source.get(self.start..self.end);
        }
        let position = |offset| {
            let mut size = 0usize;
            for (byte, ch) in source.char_indices() {
                if size == offset {
                    return Some(byte);
                }
                size = size.checked_add(ch.len_utf16())?;
            }
            (size == offset).then_some(source.len())
        };
        source.get(position(self.start)?..position(self.end)?)
    }
}
impl UnitFactor {
    pub fn new(id: &str, exponent: i32, span: Span) -> Self {
        Self {
            id: id.into(),
            exponent,
            count: BigInt::one(),
            span,
            open: false,
            stated: false,
        }
    }
}
impl Node {
    pub fn new(kind: Expr, span: Span) -> Self {
        Self { kind, span }
    }
    pub fn number(n: Fraction, span: Span) -> Self {
        Self::new(Expr::Number(n, None), span)
    }
    pub fn parts(&self) -> Vec<&Self> {
        match &self.kind {
            Expr::Binary(_, a, b) => vec![a, b],
            Expr::Quantity(n, _)
            | Expr::PerUnit(n, _)
            | Expr::Percent(n)
            | Expr::Negate(n)
            | Expr::Factorial(n, _)
            | Expr::Timestamp(n)
            | Expr::Convert(n, _, _) => vec![n],
            Expr::Call(_, args, _) => args.iter().collect(),
            _ => vec![],
        }
    }
    /// Fold only expressions over plain numbers. Bound the size of all
    /// intermediates independently of the evaluator's larger result limits.
    pub fn folded(&self) -> Option<Fraction> {
        self.fold_with(Self::folded)
    }
    pub(crate) fn fold_with(
        &self,
        mut child: impl FnMut(&Self) -> Option<Fraction>,
    ) -> Option<Fraction> {
        let result = match &self.kind {
            Expr::Number(n, _) => n.clone(),
            Expr::Negate(x) => child(x)?.neg(),
            Expr::Binary(operator, l, r) => {
                let a = child(l)?;
                let b = child(r)?;
                match operator {
                    Operator::Add => a.add(b),
                    Operator::Subtract => a.sub(b),
                    Operator::Multiply => unitcast_number::product(&a, &b),
                    Operator::Divide => unitcast_number::quotient(&a, &b)?,
                    Operator::Power => return None,
                }
            }
            _ => return None,
        };
        (result.numer().bits() <= 4096 && result.denom().bits() <= 4096).then_some(result)
    }
}
