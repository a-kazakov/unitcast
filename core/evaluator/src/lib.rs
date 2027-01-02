#![forbid(unsafe_code)]
//! Resolve a parsed expression to base quantities or an instant. The original
//! source and requested target travel with the result, independently of value.
mod arithmetic;
mod calendar;
mod lengths;
mod source;

use calendar::CalendarSpan;
use jiff::civil::{Date, Time};
pub use lengths::units_on_calendar;
use std::collections::BTreeMap;
use unitcast_catalog::{Catalog, Conversion, Factor};
use unitcast_number::{Fraction, One, Scalar, Zero, integer};
use unitcast_parser::{
    Dimension, Expr, NamedZone, Node, Operator, Span, Target, UnitFactor, ZoneResolver,
};

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub struct EvaluationError {
    pub reason: Reason,
    pub span: Span,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Reason {
    Undefined,
    OutOfDomain,
    TooLarge,
    MissingRate,
    TooComplex,
}
use Reason::*;
impl From<unitcast_number::Error> for Reason {
    fn from(err: unitcast_number::Error) -> Self {
        match err {
            unitcast_number::Error::TooLarge => TooLarge,
            unitcast_number::Error::Undefined => Undefined,
            _ => OutOfDomain,
        }
    }
}
type Calc<T> = Result<T, Reason>;

#[derive(Debug, Clone)]
pub enum Evaluation {
    Amount(Amount),
    Date(Date),
    Time(Time),
    PointInTime(PointInTime),
}

#[derive(Debug, Clone)]
pub struct Amount {
    pub value: Scalar,
    pub dimension: Dimension,
    pub source: Option<Target>,
    pub target: Option<Target>,
    pub is_written: bool,
    pub parts: Vec<AmountPart>,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AmountPart {
    pub number: Fraction,
    pub unit: String,
}

impl Amount {
    pub fn unit(&self) -> Vec<Factor> {
        factors(unit(&self.source))
    }
}

#[derive(Debug, Clone)]
pub struct PointInTime {
    pub at: jiff::ZonedDateTime,
    pub zone: NamedZone,
}

pub struct Evaluator<'a> {
    pub catalog: &'a Catalog,
    pub conversion: Conversion<'a>,
    here: NamedZone,
    zones: &'a dyn ZoneResolver,
    cancellation: Option<&'a dyn unitcast_parser::Cancellation>,
}

pub fn factors(unit: &[UnitFactor]) -> Vec<Factor> {
    unit.iter()
        .map(|u| {
            let id = if u.count.is_one() {
                u.id.clone()
            } else {
                format!("{} {}", u.count, u.id)
            };
            (id, u.exponent)
        })
        .collect()
}

fn unit(source: &Option<Target>) -> &[UnitFactor] {
    match source {
        Some(Target::Unit(items)) => items,
        _ => &[],
    }
}

/// Intermediate real or complex measurement. A step has a zero so it can
/// be displayed on a scale, but that zero must drop out of a product.
#[derive(Debug)]
struct Measure {
    value: Scalar,
    dimension: Dimension,
    source: Option<Target>,
    zero: Fraction,
    calendar: Option<CalendarSpan>,
    step: bool,
}

impl Measure {
    fn plain(value: Scalar) -> Self {
        Self {
            value,
            dimension: Dimension::default(),
            source: None,
            zero: Fraction::zero(),
            calendar: None,
            step: false,
        }
    }
    fn is_plain(&self) -> bool {
        self.dimension.is_none() && unit(&self.source).is_empty()
    }
    fn real(&self) -> Calc<&Fraction> {
        self.value.real().ok_or(OutOfDomain)
    }
    fn with_value(mut self, value: Scalar) -> Self {
        self.value = value;
        self.calendar = None;
        self.step = false;
        self
    }
}

enum Value {
    Amount(Box<Measure>),
    Moment(PointInTime),
    Date(Date),
    Clock(Time, Option<NamedZone>),
}
impl Value {
    fn date(date: Date) -> Calc<Self> {
        (1..=9999)
            .contains(&date.year())
            .then_some(Self::Date(date))
            .ok_or(OutOfDomain)
    }
    fn amount(self) -> Calc<Measure> {
        if let Self::Amount(m) = self {
            Ok(*m)
        } else {
            Err(OutOfDomain)
        }
    }
}

impl<'a> Evaluator<'a> {
    pub fn new(
        catalog: &'a Catalog,
        rates: &'a BTreeMap<String, Fraction>,
        here: NamedZone,
        zones: &'a dyn ZoneResolver,
    ) -> Self {
        Self {
            catalog,
            conversion: catalog.conversion(rates),
            here,
            zones,
            cancellation: None,
        }
    }

    pub fn with_cancellation(
        mut self,
        flag: Option<&'a dyn unitcast_parser::Cancellation>,
    ) -> Self {
        self.cancellation = flag;
        self
    }

    pub fn evaluate(&self, tree: &Node) -> Result<Evaluation, EvaluationError> {
        let value = self.value(tree)?;
        let target = tree.target().cloned();
        match value {
            Value::Amount(m) if m.dimension.0.values().all(Fraction::is_integer) => {
                let (is_written, parts) = source::written(self.catalog, tree);
                Ok(Evaluation::Amount(Amount {
                    value: m.value.cleaned(),
                    dimension: m.dimension,
                    source: m.source,
                    target,
                    is_written,
                    parts,
                }))
            }
            Value::Date(date) => Ok(Evaluation::Date(date)),
            Value::Clock(time, _) => Ok(Evaluation::Time(time)),
            Value::Moment(point) => point
                .finish()
                .map(Evaluation::PointInTime)
                .map_err(|reason| EvaluationError {
                    reason,
                    span: tree.span,
                }),
            _ => Err(EvaluationError {
                reason: OutOfDomain,
                span: tree.span,
            }),
        }
    }

    /// Postorder traversal with a bounded work stack. An error keeps the span
    /// of the operation that failed even inside a deeply nested expression.
    fn value(&self, tree: &Node) -> Result<Value, EvaluationError> {
        let mut work = vec![(tree, None)];
        let mut values = Vec::new();
        let mut remaining = 4096u32;
        while let Some((node, children)) = work.pop() {
            let error = |reason| EvaluationError {
                reason,
                span: node.span,
            };
            if self.cancellation.is_some_and(|flag| flag.cancelled()) {
                return Err(error(TooComplex));
            }
            if let Some(start) = children {
                let args = values.drain(start..).collect();
                values.push(self.calculate(node, args).map_err(error)?);
            } else {
                remaining = remaining.checked_sub(1).ok_or(error(TooLarge))?;
                let children = node.parts();
                if work.len().saturating_add(children.len()) > 4096 {
                    return Err(error(TooLarge));
                }
                work.push((node, Some(values.len())));
                work.extend(children.into_iter().rev().map(|n| (n, None)));
            }
        }
        values.pop().ok_or(EvaluationError {
            reason: OutOfDomain,
            span: tree.span,
        })
    }

    fn calculate(&self, node: &Node, args: Vec<Value>) -> Calc<Value> {
        let mut args = args.into_iter();
        let mut next = || args.next().ok_or(OutOfDomain);
        let answer = match &node.kind {
            Expr::Number(x, _) => {
                // Both the significant digits and the decimal exponent cost space.
                if x.numer().bits().max(x.denom().bits()) > 16_610
                    || x.numer().magnitude().to_string().len() > 5000
                    || x.denom().to_string().len() > 5000
                {
                    return Err(TooLarge);
                }
                Measure::plain(x.clone().into())
            }
            Expr::Constant(c) => Measure::plain(c.value()),
            Expr::Quantity(_, unit) => self.quantity(next()?.amount()?.value, unit)?,
            Expr::PerUnit(_, unit) => {
                self.product(next()?.amount()?, self.quantity(1.into(), unit)?, false)?
            }
            Expr::Negate(_) => next()?.amount()?.negate()?,
            Expr::Percent(_) => {
                let n = next()?.amount()?;
                n.real()?;
                Measure {
                    source: Some(Target::Percent),
                    ..Measure::plain(n.value.div(&100.into())?)
                }
            }
            Expr::Factorial(_, step) => Measure::plain(next()?.amount()?.value.factorial(*step)?),
            Expr::Binary(op, a, _) => return self.binary(*op, a, next()?, next()?),
            Expr::Call(f, _, angle) => {
                let arguments = args.map(Value::amount).collect::<Calc<Vec<_>>>()?;
                self.call(*f, arguments, angle.as_ref())?
            }
            Expr::Convert(_, target, numeric) => match (next()?, target) {
                (Value::Amount(m), _) => self.convert(*m, target, *numeric)?,
                (Value::Moment(p), Target::Date) => return Value::date(p.at.date()),
                (Value::Moment(p), Target::Time) => {
                    return Ok(Value::Clock(p.finish()?.at.time(), None));
                }
                (v @ Value::Moment(_), Target::Timestamp) => return Ok(v),
                _ => return Err(OutOfDomain),
            },
            Expr::Interval(a, b, reference) => {
                let (end, start) = (next()?, next()?);
                let clock = |v| match v {
                    Value::Clock(t, z) => (Some(t), z),
                    _ => (None, None),
                };
                if let Value::Moment(ref p) = start {
                    let next = self.occurrence(*a.clone(), p.at.timestamp())?;
                    return self.binary(Operator::Subtract, a, next, start);
                }
                let end = (a.as_ref(), clock(end));
                let start = (b.as_ref(), clock(start));
                let expr = Node::clock_interval(end, start, *reference, &self.here, self.zones)
                    .ok_or(OutOfDomain)?;
                return self
                    .value(&Node::new(expr, a.span.union(b.span)))
                    .map_err(|e| e.reason);
            }
            Expr::AtZone(_, zone) => {
                let Value::Moment(p) = next()? else {
                    return Err(OutOfDomain);
                };
                return Ok(Value::Moment(self.at_zone(p.at.timestamp(), zone)?));
            }
            Expr::Now(t) => return Ok(Value::Moment(self.at_zone(*t, &self.here)?)),
            Expr::Date(date) => return Value::date(*date),
            Expr::Moment(local, zone) => return Ok(Value::Moment(self.moment(*local, zone)?)),
            Expr::Time(time) => return Ok(Value::Clock(*time, None)),
            Expr::SourceZone(_, zone) => {
                let Value::Clock(t, _) = next()? else {
                    return Err(OutOfDomain);
                };
                return Ok(Value::Clock(t, Some(zone.clone())));
            }
            Expr::Timestamp(_) => {
                return Ok(Value::Moment(self.timestamp(next()?.amount()?.real()?)?));
            }
        };
        Ok(Value::Amount(Box::new(answer)))
    }

    fn binary(&self, op: Operator, source: &Node, left: Value, right: Value) -> Calc<Value> {
        use Value::*;
        Ok(match (left, right) {
            (Clock(a, _), Clock(b, _)) if op == Operator::Subtract => {
                Amount(Box::new(self.elapsed(a.duration_since(b))?))
            }
            (Date(a), Date(b)) if op == Operator::Subtract => {
                Amount(Box::new(self.difference(a, b)?))
            }
            (Date(d), Clock(t, zone)) if op == Operator::Add => {
                let zone = zone.as_ref().or_else(|| source.date_zone());
                Moment(self.moment(d.to_datetime(t), zone.unwrap_or(&self.here))?)
            }
            (Moment(a), Moment(b)) if op == Operator::Subtract => {
                Amount(Box::new(self.elapsed(a.at.duration_since(&b.at))?))
            }
            (p @ (Moment(_) | Date(_)), Amount(m))
                if matches!(op, Operator::Add | Operator::Subtract) =>
            {
                let mut span = m
                    .calendar
                    .clone()
                    .unwrap_or(CalendarSpan::seconds(m.real()?.clone()));
                if op == Operator::Subtract {
                    span = span.scale(&integer(-1));
                }
                self.shift(p, span)?
            }
            (Amount(a), Amount(b)) => Amount(Box::new(match op {
                Operator::Add | Operator::Subtract => self.sum(*a, *b, op == Operator::Subtract)?,
                Operator::Multiply | Operator::Divide => {
                    self.product(*a, *b, op == Operator::Divide)?
                }
                Operator::Power => self.power(*a, b.value)?,
            })),
            _ => return Err(OutOfDomain),
        })
    }
}
