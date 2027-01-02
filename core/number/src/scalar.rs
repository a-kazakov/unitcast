//! Screen arithmetic stores just the value for ordinary fractions. For operations that
//! can round, it retains enough of the expression to calculate again on a long press.

use crate::{
    BigInt, Constant, Error, Error::*, Fraction, Function, One, Signed, Zero, decimal, integer, pi,
};
use std::ops::{Add, Mul, Neg, Sub};
use std::sync::Arc;

pub(crate) type Calc<T> = Result<T, Error>;
pub(crate) const MAX_BITS: u64 = 40_000;
const MAX_DEPTH: u16 = 128;
const MAX_NODES: u16 = 4096;

#[derive(Debug, Clone, PartialEq, Eq)]
pub(crate) enum Value {
    Finite(Fraction, Fraction),
    Infinity(bool),
}

#[derive(Debug, Clone, Copy)]
pub(crate) enum Op {
    Constant(Constant),
    Add,
    Sub,
    Mul,
    Div,
    Function(Function),
    Factorial(u32),
    Uncertain,
    WithoutForm,
}

#[derive(Debug)]
pub(crate) struct Trace {
    pub(crate) op: Op,
    pub(crate) args: Vec<Scalar>,
    depth: u16,
    nodes: u16,
}

/// A finite pair of fractions or one of the two infinities. Equality compares
/// values, independently of how an answer was reached.
#[derive(Debug, Clone)]
pub struct Scalar {
    pub(crate) value: Value,
    pub(crate) trace: Option<Arc<Trace>>,
    pub(crate) flipped: bool,
}
impl PartialEq for Scalar {
    fn eq(&self, other: &Self) -> bool {
        self.value == other.value
    }
}
impl Eq for Scalar {}

impl From<Fraction> for Scalar {
    fn from(n: Fraction) -> Self {
        Self::complex(n, Fraction::zero())
    }
}

impl From<i64> for Scalar {
    fn from(n: i64) -> Self {
        integer(n).into()
    }
}

impl Scalar {
    fn simple(value: Value) -> Self {
        Self {
            value,
            trace: None,
            flipped: false,
        }
    }
    pub fn complex(re: Fraction, im: Fraction) -> Self {
        Self::simple(Value::Finite(re, im))
    }
    pub fn imaginary() -> Self {
        Self::complex(Fraction::zero(), Fraction::one())
    }
    pub fn infinity(negative: bool) -> Self {
        Self::simple(Value::Infinity(negative))
    }
    pub fn real(&self) -> Option<&Fraction> {
        self.value.real()
    }
    pub fn parts(&self) -> Option<(&Fraction, &Fraction)> {
        self.value.parts()
    }
    pub fn is_zero(&self) -> bool {
        self.value.is_zero()
    }
    pub fn magnitude(&self) -> Self {
        if self.is_negative() {
            self.negated()
        } else {
            self.clone()
        }
    }
    pub fn is_negative(&self) -> bool {
        self.value.negative()
    }
    /// Drop residual components introduced by circular functions at a branch cut.
    pub fn cleaned(&self) -> Self {
        Self {
            value: self.value.cleaned(),
            ..self.clone()
        }
    }

    /// A scale for which symbolic transformations do not apply. Decimal replay
    /// remains possible for a long press.
    pub fn without_form(&self) -> Calc<Self> {
        Self::calculated(self.value.clone(), Op::WithoutForm, vec![self.clone()])
    }

    pub fn is_infinite(&self) -> bool {
        matches!(self.value, Value::Infinity(_))
    }

    pub fn negated(&self) -> Self {
        Self {
            value: self.value.negated(),
            trace: self.trace.clone(),
            flipped: self.trace.is_some() && !self.flipped,
        }
    }

    /// A catalog factor represented as a rational coefficient times a power of π.
    pub fn scaled(coefficient: Fraction, pi_power: i32) -> Calc<Self> {
        let factor = Self::from(coefficient);
        if pi_power == 0 {
            return Ok(factor);
        }
        let constant = Constant::Pi.value();
        if pi_power == 1 {
            return factor.mul(&constant);
        }
        factor.mul(&constant.pow(&Self::from(i64::from(pi_power)))?)
    }

    fn calculated(value: Value, op: Op, args: Vec<Self>) -> Calc<Self> {
        value.check()?;
        let mut depth = 1;
        let mut nodes = 1u16;
        for arg in &args {
            if let Some(trace) = &arg.trace {
                depth = depth.max(trace.depth.saturating_add(1));
                nodes = nodes.saturating_add(trace.nodes);
            } else {
                nodes = nodes.saturating_add(1);
            }
        }
        if depth > MAX_DEPTH || nodes > MAX_NODES {
            return Err(TooLarge);
        }
        Ok(Self {
            value,
            trace: Some(Arc::new(Trace {
                op,
                args,
                depth,
                nodes,
            })),
            flipped: false,
        })
    }

    fn binary(&self, other: &Self, op: Op) -> Calc<Self> {
        let value = self.value.binary(&other.value, op)?;
        if self.trace.is_none() && other.trace.is_none() {
            value.check()?;
            Ok(Self::simple(value))
        } else {
            Self::calculated(value, op, vec![self.clone(), other.clone()])
        }
    }
    pub fn add(&self, other: &Self) -> Calc<Self> {
        self.binary(other, Op::Add)
    }
    pub fn sub(&self, other: &Self) -> Calc<Self> {
        self.binary(other, Op::Sub)
    }
    pub fn mul(&self, other: &Self) -> Calc<Self> {
        self.binary(other, Op::Mul)
    }
    pub fn div(&self, other: &Self) -> Calc<Self> {
        self.binary(other, Op::Div)
    }
    pub fn pow(&self, other: &Self) -> Calc<Self> {
        // For fractional powers of e, replay exp(x) directly. Integer powers
        // keep exact multiplication so that e² and e × e still cancel.
        if !self.flipped
            && matches!(
                self.trace.as_ref().map(|t| t.op),
                Some(Op::Constant(Constant::E))
            )
            && other.real().is_some_and(|x| !x.is_integer())
        {
            return Function::Exponential.apply(std::slice::from_ref(other));
        }
        Function::Power.apply(&[self.clone(), other.clone()])
    }
    pub fn factorial(&self, step: u32) -> Calc<Self> {
        let value = self.value.factorial(step)?;
        Self::calculated(value, Op::Factorial(step), vec![self.clone()])
    }
}

impl Constant {
    pub fn value(self) -> Scalar {
        let value = match self {
            Self::Pi => pi(),
            Self::Tau => pi().mul(BigInt::from(2)),
            Self::E => decimal("2.71828182845904523536028747135266249775724709369995957496696763")
                .unwrap_or_default(),
            Self::Phi => {
                decimal("1.61803398874989484820458683436563811772030917980576286213544862")
                    .unwrap_or_default()
            }
            Self::ImaginaryUnit => return Scalar::imaginary(),
            Self::Infinity => return Scalar::infinity(false),
        };
        Scalar {
            value: Value::of(value),
            trace: Some(Arc::new(Trace {
                op: Op::Constant(self),
                args: vec![],
                depth: 1,
                nodes: 1,
            })),
            flipped: false,
        }
    }
}

impl Function {
    pub fn apply(self, args: &[Scalar]) -> Calc<Scalar> {
        if args.len() > usize::from(MAX_NODES) {
            return Err(TooLarge);
        }
        let mut values: Vec<_> = args.iter().map(|x| x.value.cleaned()).collect();
        let replay = self.correct_jump(args, &mut values)?;
        let result = self.calculate(&values)?;
        match replay {
            Some(op) => Scalar::calculated(result, op, args.to_vec()),
            None => Ok(Scalar::simple(result)),
        }
    }
}

pub(crate) fn over(a: &Fraction, b: &Fraction) -> Calc<Fraction> {
    crate::quotient(a, b).ok_or(OutOfDomain)
}

impl Value {
    pub(crate) fn of(n: Fraction) -> Self {
        Self::Finite(n, Fraction::zero())
    }
    pub(crate) fn int(n: i64) -> Self {
        Self::of(integer(n))
    }
    pub(crate) fn real(&self) -> Option<&Fraction> {
        match self {
            Self::Finite(re, im) if im.is_zero() => Some(re),
            _ => None,
        }
    }
    pub(crate) fn number(&self) -> Calc<&Fraction> {
        self.real().ok_or(OutOfDomain)
    }
    pub(crate) fn parts(&self) -> Option<(&Fraction, &Fraction)> {
        match self {
            Self::Finite(a, b) => Some((a, b)),
            _ => None,
        }
    }
    pub(crate) fn is_zero(&self) -> bool {
        self.real().is_some_and(Zero::is_zero)
    }
    pub(crate) fn negative(&self) -> bool {
        match self {
            Self::Infinity(sign) => *sign,
            Self::Finite(a, _) => a.is_negative(),
        }
    }
    pub(crate) fn is_complex(&self) -> bool {
        matches!(self,Self::Finite(_,b) if !b.is_zero())
    }
    pub(crate) fn negated(&self) -> Self {
        match self {
            Self::Infinity(sign) => Self::Infinity(!*sign),
            Self::Finite(a, b) => Self::Finite(a.neg(), b.neg()),
        }
    }
    pub(crate) fn check(&self) -> Calc<()> {
        if let Some((a, b)) = self.parts()
            && [a, b]
                .iter()
                .any(|v| v.numer().bits().max(v.denom().bits()) > MAX_BITS)
        {
            return Err(TooLarge);
        }
        Ok(())
    }

    pub(crate) fn binary(&self, rhs: &Self, op: Op) -> Calc<Self> {
        use Value::{Finite, Infinity};
        match op {
            Op::Add | Op::Sub if rhs.is_zero() => Ok(self.clone()),
            Op::Add => match (self, rhs) {
                (Finite(a, b), Finite(c, d)) => Ok(Finite(a.add(c), b.add(d))),
                (Infinity(x), Infinity(y)) if x != y => Err(Undefined),
                (Infinity(_), _) => Ok(self.clone()),
                _ => Ok(rhs.clone()),
            },
            Op::Sub => self.binary(&rhs.negated(), Op::Add),
            Op::Mul => match (self, rhs) {
                (Finite(a, b), Finite(c, d)) if b.is_zero() && d.is_zero() => {
                    Ok(Self::of(crate::product(a, c)))
                }
                (Finite(a, b), Finite(c, d)) => {
                    Ok(Finite(a.mul(c).sub(b.mul(d)), a.mul(d).add(b.mul(c))))
                }
                _ if self.is_zero() || rhs.is_zero() || self.is_complex() || rhs.is_complex() => {
                    Err(Undefined)
                }
                _ => Ok(Infinity(self.negative() != rhs.negative())),
            },
            Op::Div => match (self, rhs) {
                _ if rhs.is_zero() => {
                    if self.is_zero() {
                        Err(Undefined)
                    } else {
                        Ok(Infinity(false))
                    }
                }
                (Infinity(_), Infinity(_)) => Err(Undefined),
                (_, Infinity(_)) => Ok(Self::int(0)),
                (Infinity(_), _) if rhs.is_complex() => Err(Undefined),
                (Infinity(_), _) => Ok(Infinity(self.negative() != rhs.negative())),
                (Finite(a, b), Finite(c, d)) if d.is_zero() => Ok(Finite(over(a, c)?, over(b, c)?)),
                (Finite(a, b), Finite(c, d)) => {
                    let norm = c.mul(c).add(d.mul(d));
                    Ok(Finite(
                        over(&a.mul(c).add(b.mul(d)), &norm)?,
                        over(&b.mul(c).sub(a.mul(d)), &norm)?,
                    ))
                }
            },
            _ => Err(OutOfDomain),
        }
    }

    /// Remove arithmetic noise only at branch cuts and when showing a result.
    pub(crate) fn cleaned(&self) -> Self {
        if let Self::Finite(a, b) = self
            && !b.is_zero()
        {
            let magnitude = BigInt::from(10u8).pow(13);
            if b.abs().mul(&magnitude) < a.abs() {
                return Self::of(a.clone());
            }
            if a.abs().mul(magnitude) < b.abs() {
                return Self::Finite(Fraction::zero(), b.clone());
            }
        }
        self.clone()
    }
}
