//! Re-evaluation at a caller-selected precision. Only the arithmetic is repeated,
//! so the readings, exchange rates and unit choices stay those of the query.

mod complex;
use crate::fixed::Fixed;
use crate::functions::root;
use crate::scalar::{Calc, MAX_BITS, Op, Value, over};
use crate::text::significant;
use crate::{
    BigInt, Constant, Error::*, Fraction, Function, Function::*, Scalar, Signed, ToPrimitive, Zero,
    integer, ten,
};
use num_integer::Integer;
use std::ops::{Add, Div, Mul, Neg, Sub};

struct Extended {
    digits: u32,
    math: Fixed,
}

impl Extended {
    fn replay(&self, value: &Scalar) -> Calc<Value> {
        let Some(trace) = &value.trace else {
            return Ok(value.value.clone());
        };
        let args = trace
            .args
            .iter()
            .map(|v| self.replay(v))
            .collect::<Calc<Vec<_>>>()?;
        let result = match trace.op {
            Op::WithoutForm => args.first().ok_or(OutOfDomain)?.clone(),
            Op::Uncertain => return Err(OutOfDomain),
            Op::Constant(c) => Value::of(match c {
                Constant::Pi => self.math.pi(),
                Constant::Tau => self.math.pi().mul(BigInt::from(2)),
                Constant::E => self.math.exp(&integer(1))?,
                Constant::Phi => self.sqrt(&integer(5))?.add(integer(1)).div(BigInt::from(2)),
                _ => return Err(OutOfDomain),
            }),
            Op::Function(f) => self.apply(f, &args)?,
            Op::Factorial(step) => args.first().ok_or(OutOfDomain)?.factorial(step)?,
            _ => args
                .first()
                .ok_or(OutOfDomain)?
                .binary(args.get(1).ok_or(OutOfDomain)?, trace.op)?,
        };
        result.check()?;
        Ok(if value.flipped {
            result.negated()
        } else {
            result
        })
    }

    fn sqrt(&self, x: &Fraction) -> Calc<Fraction> {
        root(x, 2, self.digits.saturating_add(25))
    }

    fn power(&self, base: &Fraction, exponent: &Fraction) -> Calc<Fraction> {
        if base.is_zero() {
            return if exponent.is_positive() {
                Ok(integer(0))
            } else {
                Err(OutOfDomain)
            };
        }
        let bits = base.numer().bits().max(base.denom().bits());
        if exponent.is_integer() {
            let n = exponent
                .numer()
                .to_i32()
                .filter(|n| n.unsigned_abs() <= 999_999_999)
                .ok_or(TooLarge)?;
            if bits <= 1 || bits.saturating_mul(u64::from(n.unsigned_abs())) <= MAX_BITS {
                return Ok(base.pow(n));
            }
        } else if base.is_negative() {
            return Err(OutOfDomain);
        }
        let result = self.math.exp(&self.math.ln(&base.abs())?.mul(exponent))?;
        let sign = base.is_negative() && exponent.numer().is_odd();
        Ok(self.math.rounded(&if sign { result.neg() } else { result }))
    }

    fn nth(&self, x: &Fraction, n: &Fraction) -> Calc<Fraction> {
        let odd = n.is_integer() && n.numer().is_odd();
        if x.is_negative() && !odd {
            return Err(OutOfDomain);
        }
        let result = if n.is_integer()
            && let Some(k) = n.numer().to_u32().filter(|&v| v <= 100)
        {
            root(&x.abs(), k, self.digits.saturating_add(25))?
        } else {
            self.power(&x.abs(), &over(&integer(1), n)?)?
        };
        Ok(if x.is_negative() {
            result.neg()
        } else {
            result
        })
    }

    fn angle(&self, f: Function, x: &Fraction) -> Calc<Fraction> {
        let other = |v: &Fraction| self.sqrt(&integer(1).sub(v.pow(2)));
        let raw = match f {
            ArcSine => self.math.angle(x, &other(x)?)?,
            ArcCosine => self.math.angle(&other(x)?, x)?,
            ArcTangent => self.math.angle(x, &integer(1))?,
            ArcCotangent => self.math.angle(&integer(1), x)?,
            ArcSecant => return self.angle(ArcCosine, &over(&integer(1), x)?),
            ArcCosecant => return self.angle(ArcSine, &over(&integer(1), x)?),
            _ => return Err(OutOfDomain),
        };
        let degrees = self
            .math
            .near_zero(&over(&raw.mul(BigInt::from(180)), &self.math.pi())?);
        Ok(degrees.mul(self.math.pi()).div(BigInt::from(180)))
    }

    fn apply(&self, f: Function, args: &[Value]) -> Calc<Value> {
        let first = args.first().ok_or(OutOfDomain)?;
        if let Value::Infinity(negative) = first
            && args.len() == 1
        {
            return self.limit(f, *negative);
        }
        let second = args.get(1);
        let is = |holds: fn(&Fraction) -> bool| second.and_then(Value::real).is_some_and(holds);
        let complex = args.iter().any(Value::is_complex)
            || first.negative()
                && match f {
                    SquareRoot | NaturalLogarithm | Logarithm => true,
                    Power => is(|n| !n.is_integer()),
                    AnyRoot => !is(|n| n.is_integer() && n.numer().is_odd()),
                    _ => false,
                }
            || f == Logarithm && second.is_some_and(Value::negative);
        if complex && !matches!(f, Argument | Absolute) {
            return self.complex(f, args);
        }
        let x = || first.number();
        let y = || args.get(1).ok_or(OutOfDomain)?.number();
        let result = match f {
            SquareRoot => self.sqrt(x()?)?,
            CubeRoot => self.nth(x()?, &integer(3))?,
            AnyRoot => self.nth(x()?, y()?)?,
            Power => self.power(x()?, y()?)?,
            NaturalLogarithm => self.math.near_zero(&self.math.ln(x()?)?),
            Logarithm => self
                .math
                .near_zero(&over(&self.math.ln(x()?)?, &self.math.ln(y()?)?)?),
            Exponential => self.math.rounded(&self.math.exp(x()?)?),
            Sine | Cosine | Tangent | Cotangent | Secant | Cosecant => {
                let (s, c) = self.math.sin_cos(x()?)?;
                let v = match f {
                    Sine => s,
                    Cosine => c,
                    Tangent => over(&s, &c)?,
                    Cotangent => over(&c, &s)?,
                    Secant => over(&integer(1), &c)?,
                    _ => over(&integer(1), &s)?,
                };
                self.math.near_zero(&v)
            }
            ArcSine | ArcCosine | ArcTangent | ArcCotangent | ArcSecant | ArcCosecant => {
                self.angle(f, x()?)?
            }
            Argument => {
                let (a, b) = first.parts().ok_or(OutOfDomain)?;
                self.math.rounded(&self.math.angle(b, a)?)
            }
            Absolute if first.is_complex() => {
                let (a, b) = first.parts().ok_or(OutOfDomain)?;
                self.sqrt(&a.pow(2).add(b.pow(2)))?
            }
            HyperbolicSine | HyperbolicCosine | HyperbolicTangent | HyperbolicCotangent => {
                let up = self.math.exp(x()?)?;
                let down = self.math.exp(&x()?.neg())?;
                let s = (&up).sub(&down);
                let c = up.add(down);
                self.math.rounded(&match f {
                    HyperbolicSine => s.div(BigInt::from(2)),
                    HyperbolicCosine => c.div(BigInt::from(2)),
                    HyperbolicTangent => over(&s, &c)?,
                    _ => over(&c, &s)?,
                })
            }
            InverseHyperbolicSine | InverseHyperbolicCosine => {
                let x = x()?;
                let offset = if f == InverseHyperbolicSine { 1 } else { -1 };
                let n = x.abs().add(self.sqrt(&x.pow(2).add(integer(offset)))?);
                self.math.rounded(&self.math.ln(&n)?.mul(x.signum()))
            }
            InverseHyperbolicTangent | InverseHyperbolicCotangent => {
                let x = if f == InverseHyperbolicCotangent {
                    over(&integer(1), x()?)?
                } else {
                    x()?.clone()
                };
                self.math.rounded(
                    &self
                        .math
                        .ln(&over(&integer(1).add(&x), &integer(1).sub(&x))?)?
                        .div(BigInt::from(2)),
                )
            }
            Hypotenuse => {
                let sum = args.iter().try_fold(integer(0), |sum, v| {
                    Ok::<_, crate::Error>(sum.add(v.number()?.pow(2)))
                })?;
                self.sqrt(&sum)?
            }
            StandardDeviation => self.sqrt(Variance.calculate(args)?.number()?)?,
            _ => return f.calculate(args),
        };
        Ok(Value::of(result))
    }
}

impl Scalar {
    pub fn extended(&self, digits: u32) -> Calc<Fraction> {
        let context = Extended {
            digits,
            math: Fixed::new(digits)?,
        };
        context.replay(self)?.number().cloned()
    }

    pub fn rounded(&self, shown: &Fraction) -> bool {
        let Some(x) = self.real() else { return false };
        if self.trace.is_none() {
            return x.abs() != *shown;
        }
        let differs = |v: &Fraction, places| v.abs().sub(shown).abs().mul(ten(places)) > v.abs();
        differs(x, 12) || self.extended(120).is_ok_and(|v| differs(&v, 80))
    }

    pub(crate) fn verified(&self) -> Option<(Fraction, bool)> {
        if self.is_infinite() || self.value.is_complex() {
            return None;
        }
        if self.trace.is_none() {
            return Some((self.real()?.clone(), true));
        }
        if let Some(exact) = self.exact_fraction() {
            return Some((exact, true));
        }
        let less = self.extended(640).ok()?;
        let more = self.extended(1280).ok()?;
        if less == more {
            return Some((more, true));
        }
        if more.is_zero() || significant(&less, 100) != significant(&more, 100) {
            return None;
        }
        Some((more, false))
    }
}

impl Function {
    /// Only jump discontinuities need a second pass while typing. If the
    /// two answers cannot resolve the side, keep the boundary on screen and
    /// mark the result as unsuitable for precise copying.
    pub(crate) fn correct_jump(self, args: &[Scalar], values: &mut [Value]) -> Calc<Option<Op>> {
        if !matches!(self, Truncate | Floor | Ceiling | Modulo | Round | Sign) {
            return Ok(Some(Op::Function(self)));
        }
        let Some(first) = values.first().and_then(Value::real) else {
            return Ok(Some(Op::Function(self)));
        };
        let step = if self == Modulo {
            let Some(step) = values.get(1).and_then(Value::real).filter(|v| !v.is_zero()) else {
                return Ok(Some(Op::Function(self)));
            };
            step.clone()
        } else {
            integer(1)
        };
        let number = over(first, &step)?;
        let jump = match self {
            Sign => integer(0),
            Round => number.floor().add(Fraction::new(1.into(), 2.into())),
            _ => number.round(),
        };
        if (&number).sub(&jump).abs().mul(ten(6)) > integer(1) {
            return Ok(Some(Op::Function(self)));
        }
        if let Some(exact) = args
            .iter()
            .map(Scalar::exact_fraction)
            .collect::<Option<Vec<_>>>()
        {
            for (slot, n) in values.iter_mut().zip(exact) {
                *slot = Value::of(n)
            }
            // An exact value at the discontinuity must survive subsequent
            // calculations. Replaying the radicals could cross it.
            return Ok(None);
        }
        let other = args
            .iter()
            .map(|x| x.extended(60))
            .collect::<Calc<Vec<_>>>()?;
        let alternative = match other.as_slice() {
            [a, b] => over(a, b)?,
            [a] => a.clone(),
            _ => return Err(OutOfDomain),
        };
        let distance = (&alternative).sub(&jump).abs();
        if (&number).sub(&alternative).abs().mul(BigInt::from(2)) <= distance
            && (!distance.is_zero() || args.iter().all(|v| v.trace.is_none()))
        {
            return Ok(Some(Op::Function(self)));
        }
        if distance.mul(ten(40)) <= integer(1) {
            if let Some(first) = values.first_mut() {
                *first = Value::of(step.mul(jump));
            }
            return Ok(Some(Op::Uncertain));
        }
        for (slot, n) in values.iter_mut().zip(other) {
            *slot = Value::of(n)
        }
        Ok(Some(Op::Function(self)))
    }
}
