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
    Time(Time),
    SourceZone(Box<Node>, NamedZone),
    Moment(DateTime, NamedZone),
    Now(jiff::Timestamp),
    AtZone(Box<Node>, NamedZone),
    Interval(Box<Node>, Box<Node>, IntervalKind),
    Timestamp(Box<Node>),
    /// The date of a moment in its own zone.
    Day(Box<Node>),
    /// The unit of an inverse function. The last field says whether an
    /// enclosing operation needs just the number.
    Angle(Box<Node>, UnitFactor, bool),
}
/// A complete query: an expression and the requested form of its value. An
/// expression cannot contain a target, so a target cannot affect a calculation.
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Tree {
    pub span: Span,
    pub value: Node,
    pub target: Option<Target>,
}
impl Tree {
    /// The operation of a query without a target.
    pub fn calculation(&self) -> Option<&Expr> {
        self.target.is_none().then_some(&self.value.kind)
    }
    /// The zone in which the answer is a date or a time.
    pub fn destination(&self) -> Option<&NamedZone> {
        match self.target {
            None | Some(Target::Date | Target::Time) => self.value.destination(),
            _ => None,
        }
    }
}
impl Target {
    /// The units that a target names, one by one for a list.
    pub fn units(&self) -> &[Vec<UnitFactor>] {
        match self {
            Self::Unit(one) => std::slice::from_ref(one),
            Self::Units(all) => all,
            _ => &[],
        }
    }
    pub fn units_mut(&mut self) -> &mut [Vec<UnitFactor>] {
        match self {
            Self::Unit(one) => std::slice::from_mut(one),
            Self::Units(all) => all,
            _ => &mut [],
        }
    }
}
impl From<Node> for Tree {
    fn from(value: Node) -> Self {
        Self {
            span: value.span,
            value,
            target: None,
        }
    }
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
    Date,
    Time,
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
    pub tree: Tree,
    pub ambiguous_words: Vec<AmbiguousWord>,
    pub languages: BTreeSet<String>,
    pub(crate) alternatives: std::collections::BTreeMap<(Span, Reading), std::sync::Arc<Tree>>,
}

impl Parsed {
    /// Best complete query already found for this menu choice.
    pub fn alternative(&self, span: Span, reading: &Reading) -> Option<&Tree> {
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
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum IntervalKind {
    Distance,
    Forward(jiff::Timestamp, bool),
    Next,
}
type ClockEndpoint<'a> = (&'a Node, (Option<Time>, Option<NamedZone>));
impl Node {
    pub fn new(kind: Expr, span: Span) -> Self {
        Self { kind, span }
    }
    pub fn number(n: Fraction, span: Span) -> Self {
        Self::new(Expr::Number(n, None), span)
    }
    /// Unzoned ranges need dates only if they cross midnight.
    pub fn clock_interval(
        (end, (a, az)): ClockEndpoint<'_>,
        (start, (b, bz)): ClockEndpoint<'_>,
        reference: IntervalKind,
        here: &NamedZone,
        zones: &dyn crate::ZoneResolver,
    ) -> Option<Expr> {
        let half = matches!(reference, IntervalKind::Forward(_, true));
        let b = b.or_else(|| start.kind.abbreviated(a, true, half))?;
        let a = a.or_else(|| end.kind.abbreviated(Some(b), false, half))?;
        let (last, first) = if let IntervalKind::Forward(now, _) = reference
            && (az.is_some() || bz.is_some() || a < b)
        {
            let source = bz.unwrap_or_else(|| here.clone());
            let tz = zones.resolve(&source.id)?;
            let first = now.to_zoned_datetime(tz.clone()).date().to_datetime(b);
            let from = first.to_zoned_datetime(tz).ok()?.timestamp();
            let dest = az.unwrap_or_else(|| here.clone());
            let last = Self::next_clock(a, from, zones.resolve(&dest.id)?)?;
            (Expr::Moment(last, dest), Expr::Moment(first, source))
        } else {
            (Expr::Time(a.max(b)), Expr::Time(a.min(b)))
        };
        let node = |kind, span| Box::new(Node::new(kind, span));
        Some(Expr::Binary(
            Operator::Subtract,
            node(last, end.span),
            node(first, start.span),
        ))
    }
    pub(super) fn next_clock(
        t: Time,
        from: jiff::Timestamp,
        zone: jiff::tz::TimeZone,
    ) -> Option<DateTime> {
        let day = from.to_zoned_datetime(zone.clone()).date();
        let local = day.to_datetime(t);
        let passed = local.to_zoned_datetime(zone).ok()?.timestamp() < from;
        let date = if passed { day.tomorrow().ok()? } else { day };
        Some(date.to_datetime(t))
    }
    pub fn date_zone(&self) -> Option<&NamedZone> {
        match &self.kind {
            Expr::Binary(_, _, clock) if matches!(clock.kind, Expr::SourceZone(..)) => {
                clock.date_zone()
            }
            Expr::Binary(_, date, _) | Expr::Day(date) => date.date_zone(),
            Expr::AtZone(_, zone) | Expr::Moment(_, zone) | Expr::SourceZone(_, zone) => Some(zone),
            _ => None,
        }
    }
    /// The last change of zone survives a calendar shift or projection.
    pub fn destination(&self) -> Option<&NamedZone> {
        match &self.kind {
            Expr::AtZone(_, z) => Some(z),
            Expr::Interval(a, b, _) | Expr::Binary(_, a, b) => {
                a.destination().or_else(|| b.destination())
            }
            Expr::Day(n) | Expr::SourceZone(n, _) => n.destination(),
            _ => None,
        }
    }
    pub fn parts(&self) -> Vec<&Self> {
        match &self.kind {
            Expr::Binary(_, a, b) | Expr::Interval(a, b, _) => vec![a, b],
            Expr::Quantity(n, _)
            | Expr::PerUnit(n, _)
            | Expr::Percent(n)
            | Expr::Negate(n)
            | Expr::Factorial(n, _)
            | Expr::AtZone(n, _)
            | Expr::SourceZone(n, _)
            | Expr::Timestamp(n)
            | Expr::Day(n)
            | Expr::Angle(n, _, _) => vec![n],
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
