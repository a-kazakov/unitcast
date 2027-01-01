//! Replay the principal branch of a complex operation at copy precision.
//! Intermediate values can be complex even when the final result is real.

use super::*;
use Value::{Finite, Infinity};

impl Extended {
    pub(super) fn limit(&self, f: Function, negative: bool) -> Calc<Value> {
        match f {
            ArcTangent => self
                .angle(ArcSine, &integer(if negative { -1 } else { 1 }))
                .map(Value::of),
            ArcCotangent => self
                .angle(ArcCosine, &integer(if negative { -1 } else { 1 }))
                .map(Value::of),
            ArcSecant => self.angle(ArcCosine, &integer(0)).map(Value::of),
            ArcCosecant => Ok(Value::int(0)),
            _ => f.calculate(&[Infinity(negative)]),
        }
    }

    fn log(&self, value: &Value) -> Calc<Value> {
        let (a, b) = value.parts().ok_or(OutOfDomain)?;
        if value.is_zero() {
            return Ok(Infinity(true));
        }
        // Powers of rotations can land on the cut with residuals from
        // rounding the two components. A full turn then has log zero,
        // and a half turn takes the positive argument on the cut.
        let radius = self.sqrt(&a.pow(2).add(b.pow(2)))?;
        let tolerance = ten(self.digits.saturating_sub(2));
        if (&radius).sub(integer(1)).abs().mul(&tolerance) < integer(1)
            && b.abs().mul(&tolerance) < integer(1)
        {
            return Ok(Finite(integer(0), self.math.angle(&integer(0), a)?));
        }
        Ok(Finite(
            self.math.near_zero(&self.math.ln(&radius)?),
            self.math.angle(b, a)?,
        ))
    }

    fn exp(&self, value: &Value) -> Calc<Value> {
        let (a, b) = value.parts().ok_or(OutOfDomain)?;
        let radius = self.math.rounded(&self.math.exp(a)?);
        let (sin, cos) = self.math.sin_cos(b)?;
        Ok(Finite(
            self.math.near_zero(&cos).mul(&radius),
            self.math.near_zero(&sin).mul(radius),
        ))
    }

    fn rotation(&self, value: &Value, f: Function) -> Calc<Value> {
        let (a, b) = value.parts().ok_or(OutOfDomain)?;
        let (sin, cos) = self.math.sin_cos(a)?;
        let (up, down) = (self.math.exp(b)?, self.math.exp(&b.neg())?);
        let sinh = self.math.rounded(&(&up).sub(&down).div(BigInt::from(2)));
        let cosh = self.math.rounded(&up.add(down).div(BigInt::from(2)));
        let sin = self.math.near_zero(&sin);
        let cos = self.math.near_zero(&cos);
        let sine = Finite((&sin).mul(&cosh), (&cos).mul(&sinh));
        let cosine = Finite(cos.mul(cosh), sin.mul(sinh).neg());
        match f {
            Sine => Ok(sine),
            Cosine => Ok(cosine),
            Tangent => sine.binary(&cosine, Op::Div),
            Cotangent => cosine.binary(&sine, Op::Div),
            Secant => Value::int(1).binary(&cosine, Op::Div),
            Cosecant => Value::int(1).binary(&sine, Op::Div),
            _ => Err(OutOfDomain),
        }
    }

    pub(super) fn complex(&self, f: Function, args: &[Value]) -> Calc<Value> {
        let base = args.first().ok_or(OutOfDomain)?;
        let other = || args.get(1).ok_or(OutOfDomain);
        let i = Finite(integer(0), integer(1));
        match f {
            Power | SquareRoot | CubeRoot | AnyRoot => {
                let exponent = match f {
                    SquareRoot => Value::of(over(&integer(1), &integer(2))?),
                    CubeRoot => Value::of(over(&integer(1), &integer(3))?),
                    AnyRoot => Value::of(over(&integer(1), other()?.number()?)?),
                    _ => other()?.clone(),
                };
                // Small whole powers are already rational on both axes.
                if base.is_zero()
                    || exponent
                        .real()
                        .is_some_and(|v| v.is_integer() && v.abs() <= integer(100))
                {
                    return Power.calculate(&[base.clone(), exponent]);
                }
                self.exp(&self.log(base)?.binary(&exponent, Op::Mul)?)
            }
            NaturalLogarithm => self.log(base),
            Logarithm => self.log(base)?.binary(&self.log(other()?)?, Op::Div),
            Exponential => self.exp(base),
            Sine | Cosine | Tangent | Cotangent | Secant | Cosecant => self.rotation(base, f),
            HyperbolicSine | HyperbolicCosine | HyperbolicTangent | HyperbolicCotangent => {
                let rotated = i.binary(base, Op::Mul)?;
                if f == HyperbolicCosine {
                    return self.rotation(&rotated, Cosine);
                }
                let sinh = self.rotation(&rotated, Sine)?.binary(&i, Op::Div)?;
                if f == HyperbolicSine {
                    return Ok(sinh);
                }
                let cosh = self.rotation(&rotated, Cosine)?;
                if f == HyperbolicTangent {
                    sinh.binary(&cosh, Op::Div)
                } else {
                    cosh.binary(&sinh, Op::Div)
                }
            }
            _ => f.calculate(args),
        }
    }
}
