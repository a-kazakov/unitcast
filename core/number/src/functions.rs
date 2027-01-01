//! The fast pass keeps rational operations exact. A transcendental function rounds
//! once, after argument reduction. The high precision pass is in extended.rs.
use crate::scalar::{Calc, MAX_BITS, Op, Value, Value::*, over};
use crate::{
    BigInt, Error::*, Fraction, Function, Function::*, One, Signed, ToPrimitive, Zero, decimal,
    integer, pi, ten,
};
use num_integer::Integer;
use std::ops::{Add, Div, Mul, Neg, Sub};

const MAX_STEPS: u32 = 3000;
const MAX_DEGREE: u32 = 100;

fn count(x: &Value) -> Calc<&BigInt> {
    let v = x.number()?;
    if v.is_negative() || !v.is_integer() {
        Err(OutOfDomain)
    } else {
        Ok(v.numer())
    }
}

fn product(mut first: BigInt, steps: &BigInt, step: u32) -> Calc<BigInt> {
    let n = steps.to_u32().filter(|&x| x <= MAX_STEPS).ok_or(TooLarge)?;
    let mut result = BigInt::one();
    for _ in 0..n {
        result = result.mul(&first);
        if result.bits() > MAX_BITS {
            return Err(TooLarge);
        }
        first = first.sub(step);
    }
    Ok(result)
}

fn pick(n: &Value, k: &Value, ordered: bool) -> Calc<Value> {
    let (n, k) = (count(n)?, count(k)?);
    if k > n {
        return Ok(Value::int(0));
    }
    let rest = n.sub(k);
    let steps = if ordered { k } else { k.min(&rest) };
    let mut result = product(n.clone(), steps, 1)?;
    if !ordered {
        let factorial = product(steps.clone(), steps, 1)?;
        result = result.div(factorial);
    }
    Ok(Value::of(Fraction::from_integer(result)))
}

fn sum(args: &[Value]) -> Calc<Value> {
    args.iter()
        .try_fold(Value::int(0), |acc, x| acc.binary(x, Op::Add))
}

fn mean(args: &[Value]) -> Calc<Value> {
    sum(args)?.binary(
        &Value::int(i64::try_from(args.len()).map_err(|_| TooLarge)?),
        Op::Div,
    )
}

fn variance(args: &[Value]) -> Calc<Value> {
    if args.len() < 2 {
        return Err(OutOfDomain);
    }
    let average = mean(args)?;
    let mut squares = Fraction::zero();
    for arg in args {
        let distance = arg.number()?.sub(average.number()?);
        squares = squares.add(distance.pow(2));
        if squares.denom().bits() > MAX_BITS {
            return Err(TooLarge);
        }
    }
    Ok(Value::of(
        squares.div(BigInt::from(args.len().saturating_sub(1))),
    ))
}

fn ordered(args: &[Value], f: Function) -> Calc<Value> {
    if args.iter().any(Value::is_complex) {
        return Err(OutOfDomain);
    }
    let mut values = args.to_vec();
    values.sort_by(|a, b| {
        let rank = |v: &Value| match v {
            Infinity(true) => -1,
            Finite(..) => 0,
            Infinity(false) => 1,
        };
        rank(a).cmp(&rank(b)).then_with(|| a.real().cmp(&b.real()))
    });
    let n = values.len();
    match f {
        Minimum => values.first().cloned().ok_or(OutOfDomain),
        Maximum => values.last().cloned().ok_or(OutOfDomain),
        _ => mean(
            values
                .get(n.saturating_sub(1) / 2..=n / 2)
                .ok_or(OutOfDomain)?,
        ),
    }
}

fn whole(args: &[Value], gcd: bool) -> Calc<Value> {
    let mut result = if gcd { BigInt::zero() } else { BigInt::one() };
    for x in args {
        let n = x.number()?;
        if !n.is_integer() {
            return Err(OutOfDomain);
        }
        result = if gcd {
            result.gcd(n.numer())
        } else {
            result.lcm(n.numer())
        };
        if result.bits() > MAX_BITS {
            return Err(TooLarge);
        }
    }
    Ok(Value::of(Fraction::from_integer(result)))
}

fn machine(n: &Fraction) -> Calc<f64> {
    n.to_f64().filter(|x| x.is_finite()).ok_or(TooLarge)
}
fn rounded(v: f64) -> Calc<Fraction> {
    if !v.is_finite() {
        return Err(TooLarge);
    }
    decimal(&format!("{v:.14e}"))
}
fn near_zero(v: f64) -> Calc<Fraction> {
    if v.abs() <= 5e-16 {
        Ok(Fraction::zero())
    } else {
        rounded(v)
    }
}

fn ln(x: &Fraction) -> Calc<f64> {
    if x <= &Fraction::zero() {
        return Err(OutOfDomain);
    }
    if let Ok(n) = machine(x)
        && n > 1e-300
    {
        return Ok(n.ln());
    }
    let part = |v: &BigInt| -> Calc<f64> {
        let shift = u32::try_from(v.bits().saturating_sub(1000)).map_err(|_| TooLarge)?;
        Ok(std::ops::Shr::shr(v, shift).to_f64().ok_or(TooLarge)?.ln()
            + f64::from(shift) * std::f64::consts::LN_2)
    };
    Ok(part(x.numer())? - part(x.denom())?)
}

/// Compute the root to at least `places` decimals without first rounding the radicand.
pub(crate) fn root(x: &Fraction, degree: u32, places: u32) -> Calc<Fraction> {
    if x.is_negative() || degree == 0 || degree > MAX_DEGREE {
        return Err(OutOfDomain);
    }
    let a = x.numer().nth_root(degree);
    let b = x.denom().nth_root(degree);
    if a.pow(degree) == *x.numer() && b.pow(degree) == *x.denom() {
        return Ok(Fraction::new(a, b));
    }
    let extra = x
        .denom()
        .bits()
        .saturating_sub(x.numer().bits())
        .checked_div(u64::from(degree).saturating_mul(3))
        .ok_or(OutOfDomain)?;
    let scale = ten(places
        .saturating_add(u32::try_from(extra).map_err(|_| TooLarge)?)
        .saturating_add(1));
    let scaled = x.numer().mul(scale.pow(degree)).div(x.denom());
    Ok(Fraction::new(scaled.nth_root(degree), scale))
}

fn whole_power(x: &Fraction, n: &BigInt) -> Calc<Fraction> {
    if x.is_one() {
        return Ok(Fraction::one());
    }
    let power = n
        .to_i32()
        .filter(|v| v.unsigned_abs() <= 999_999_999)
        .ok_or(TooLarge)?;
    if x.is_zero() && power < 0 {
        return Err(OutOfDomain);
    }
    let bits = x.numer().bits().max(x.denom().bits());
    if bits <= 1 || bits.saturating_mul(u64::from(power.unsigned_abs())) <= MAX_BITS {
        return Ok(x.pow(power));
    }
    if (ln(&x.abs())? * f64::from(power)).abs() > 5000.0 * std::f64::consts::LN_10 {
        return Err(TooLarge);
    }
    // Round intermediate squares too, so powers close to one remain cheap.
    let mut remaining = power.unsigned_abs();
    let mut result = Fraction::one();
    let mut factor = x.clone();
    while remaining != 0 {
        if remaining.is_odd() {
            result = crate::text::significant(&result.mul(&factor), 60);
        }
        remaining >>= 1;
        if remaining != 0 {
            factor = crate::text::significant(&factor.pow(2), 60);
        }
    }
    if power < 0 {
        over(&Fraction::one(), &result)
    } else {
        Ok(result)
    }
}

fn positive_power(x: &Fraction, n: &Fraction) -> Calc<Fraction> {
    if n.is_integer() {
        return whole_power(x, n.numer());
    }
    if *n.denom() == BigInt::from(2) {
        return root(&whole_power(x, n.numer())?, 2, 40);
    }
    let result = rounded((ln(x)? * machine(n)?).exp())?;
    if result.is_zero() {
        Err(TooLarge)
    } else {
        Ok(result)
    }
}

fn turn(angle: &Fraction) -> Calc<f64> {
    let period = pi().mul(BigInt::from(2));
    machine(&angle.sub(over(angle, &period)?.floor().mul(period)))
}

fn polar(radius: &Fraction, angle: &Fraction) -> Calc<Value> {
    let radians = turn(angle)?;
    Ok(Finite(
        near_zero(radians.cos())?.mul(radius),
        near_zero(radians.sin())?.mul(radius),
    )
    .cleaned())
}

impl Value {
    pub(crate) fn factorial(&self, step: u32) -> Calc<Self> {
        if step == 0 {
            return Err(OutOfDomain);
        }
        let n = count(self)?;
        let steps = n.div_ceil(&BigInt::from(step));
        Ok(Self::of(Fraction::from_integer(product(
            n.clone(),
            &steps,
            step,
        )?)))
    }

    fn modulus(&self) -> Calc<Fraction> {
        let (a, b) = self.parts().ok_or(OutOfDomain)?;
        if b.is_zero() {
            return Ok(a.abs());
        }
        root(&a.pow(2).add(b.pow(2)), 2, 40)
    }

    fn argument(&self) -> Calc<Fraction> {
        let cleaned = self.cleaned();
        let (a, b) = cleaned.parts().ok_or(OutOfDomain)?;
        if a.is_zero() {
            return Ok(pi().mul(b.signum()).div(BigInt::from(2)));
        }
        if b.is_zero() {
            return Ok(if a.is_negative() {
                pi()
            } else {
                Fraction::zero()
            });
        }
        rounded(machine(&over(b, &a.abs())?)?.atan2(machine(&a.signum())?))
    }

    fn power(&self, exponent: &Value) -> Calc<Self> {
        let base = self.cleaned();
        let exp = exponent.cleaned();
        if let Infinity(negative) = exp {
            let magnitude = match base {
                Infinity(_) => integer(2),
                _ => base.modulus()?,
            };
            if magnitude.is_one() {
                return Err(Undefined);
            }
            if (magnitude < integer(1)) != negative {
                return Ok(Self::int(0));
            }
            if base.is_complex() {
                return Err(OutOfDomain);
            }
            return if base.negative() {
                Err(Undefined)
            } else {
                Ok(Infinity(false))
            };
        }
        let (a, b) = exp.parts().ok_or(OutOfDomain)?;
        if let Infinity(negative) = base {
            if !b.is_zero() {
                return Err(OutOfDomain);
            }
            if a.is_zero() {
                return Err(Undefined);
            }
            if a.is_negative() {
                return Ok(Self::int(0));
            }
            if negative && !a.is_integer() {
                return Err(Undefined);
            }
            return Ok(Infinity(negative && a.numer().is_odd()));
        }
        if base.is_zero() {
            return if a.is_zero() {
                Err(OutOfDomain)
            } else if a.is_positive() {
                Ok(Self::int(0))
            } else {
                Ok(Infinity(false))
            };
        }
        if b.is_zero() {
            if let Some(x) = base.real()
                && (x.is_positive() || a.is_integer())
            {
                return Ok(Self::of(positive_power(x, a)?));
            }
            if a.is_integer()
                && let Some(n) = a.numer().to_i32().filter(|n| n.unsigned_abs() <= 100)
            {
                let mut product = Self::int(1);
                for _ in 0..n.unsigned_abs() {
                    product = product.binary(&base, Op::Mul)?;
                    product.check()?;
                }
                return if n < 0 {
                    Self::int(1).binary(&product, Op::Div)
                } else {
                    Ok(product)
                };
            }
        }
        let radius = base.modulus()?;
        let phase = base.argument()?;
        let scale = positive_power(&radius, a)?;
        let shift = if b.is_zero() {
            Fraction::zero()
        } else {
            b.mul(near_zero(ln(&radius)?)?)
        };
        let growth = positive_power(
            crate::Constant::E.value().real().ok_or(OutOfDomain)?,
            &b.mul(&phase).neg(),
        )?;
        polar(&scale.mul(growth), &a.mul(phase).add(shift))
    }

    fn nth(&self, n: &Fraction) -> Calc<Self> {
        if n.is_zero() {
            return Err(OutOfDomain);
        }
        let odd = n.is_integer() && n.numer().is_odd();
        if let Some(v) = self.real() {
            if n.is_integer()
                && let Some(k) = n.numer().to_u32().filter(|&k| k <= MAX_DEGREE)
            {
                let size = root(&v.abs(), k, 40)?;
                if !v.is_negative() {
                    return Ok(Self::of(size));
                }
                if odd {
                    return Ok(Self::of(size.neg()));
                }
                return polar(&size, &over(&pi(), n)?);
            }
            if odd && v.is_negative() {
                return Ok(Self::of(
                    positive_power(&v.abs(), &over(&integer(1), n)?)?.neg(),
                ));
            }
        }
        if *self == Infinity(true) && odd && n.is_positive() {
            return Ok(self.clone());
        }
        self.power(&Self::of(over(&integer(1), n)?))
    }

    fn logarithm(&self) -> Calc<Self> {
        match self {
            Infinity(true) => Err(Undefined),
            Infinity(false) => Ok(self.clone()),
            _ if self.is_zero() => Ok(Infinity(true)),
            _ => Ok(Finite(near_zero(ln(&self.modulus()?)?)?, self.argument()?)),
        }
    }

    fn circular(&self, f: Function) -> Calc<Self> {
        let (re, im) = self.parts().ok_or(Undefined)?;
        let (s, c) = turn(re)?.sin_cos();
        let growth = machine(im)?;
        let (sh, ch) = (growth.sinh(), growth.cosh());
        let sine = Finite(near_zero(s * ch)?, near_zero(c * sh)?);
        let cosine = Finite(near_zero(c * ch)?, near_zero(-s * sh)?);
        match f {
            Sine => Ok(sine),
            Cosine => Ok(cosine),
            Secant => Self::int(1).binary(&cosine, Op::Div),
            Cosecant => Self::int(1).binary(&sine, Op::Div),
            Tangent | Cotangent => {
                let tan = if im.is_zero() && !cosine.is_zero() {
                    Self::of(near_zero(s / c)?)
                } else {
                    sine.binary(&cosine, Op::Div)?
                };
                if f == Cotangent {
                    Self::int(1).binary(&tan, Op::Div)
                } else {
                    Ok(tan)
                }
            }
            _ => Err(OutOfDomain),
        }
    }

    fn inverse(&self, f: Function) -> Calc<Self> {
        if matches!(f, ArcSecant | ArcCosecant) {
            return Self::int(1)
                .binary(self, Op::Div)?
                .inverse(if f == ArcSecant { ArcCosine } else { ArcSine });
        }
        if matches!(f, ArcSine | ArcCosine) && self.number()?.abs() > integer(1) {
            return Err(OutOfDomain);
        }
        let x = match self {
            Infinity(true) => f64::NEG_INFINITY,
            Infinity(false) => f64::INFINITY,
            _ => machine(self.number()?)?,
        };
        let angle = match f {
            ArcSine => x.asin(),
            ArcCosine => x.acos(),
            ArcTangent => x.atan(),
            ArcCotangent => 1f64.atan2(x),
            _ => return Err(OutOfDomain),
        };
        Ok(Self::of(
            near_zero(angle.to_degrees())?
                .mul(pi())
                .div(BigInt::from(180)),
        ))
    }

    fn hyperbolic(&self, f: Function) -> Calc<Self> {
        if f == HyperbolicCotangent {
            return Self::int(1).binary(&self.hyperbolic(HyperbolicTangent)?, Op::Div);
        }
        if f == InverseHyperbolicCotangent {
            return Self::int(1)
                .binary(self, Op::Div)?
                .hyperbolic(InverseHyperbolicTangent);
        }
        if f == InverseHyperbolicTangent {
            let v = self.number()?;
            if v.abs().is_one() {
                return Ok(Infinity(v.is_negative()));
            }
            if v.abs() > integer(1) {
                return Err(OutOfDomain);
            }
        }
        if let Infinity(sign) = self {
            return match f {
                HyperbolicSine | InverseHyperbolicSine => Ok(self.clone()),
                HyperbolicCosine => Ok(Infinity(false)),
                HyperbolicTangent => Ok(Self::int(if *sign { -1 } else { 1 })),
                InverseHyperbolicCosine if !sign => Ok(self.clone()),
                _ => Err(OutOfDomain),
            };
        }
        if let Finite(re, im) = self
            && !im.is_zero()
        {
            let rotated = Finite(im.neg(), re.clone());
            let sine = rotated
                .circular(Sine)?
                .binary(&Finite(integer(0), integer(-1)), Op::Mul)?;
            let cosine = rotated.circular(Cosine)?;
            return match f {
                HyperbolicSine => Ok(sine),
                HyperbolicCosine => Ok(cosine),
                HyperbolicTangent => sine.binary(&cosine, Op::Div),
                _ => Err(OutOfDomain),
            };
        }
        let x = machine(self.number()?)?;
        Ok(Self::of(rounded(match f {
            HyperbolicSine => x.sinh(),
            HyperbolicCosine => x.cosh(),
            HyperbolicTangent => x.tanh(),
            InverseHyperbolicSine => x.asinh(),
            InverseHyperbolicCosine if x >= 1. => x.acosh(),
            InverseHyperbolicTangent => x.atanh(),
            _ => return Err(OutOfDomain),
        })?))
    }
}

impl Function {
    pub fn arity(self) -> Option<usize> {
        match self {
            Average
            | Median
            | Sum
            | Minimum
            | Maximum
            | StandardDeviation
            | Variance
            | Hypotenuse
            | GreatestCommonDivisor
            | LeastCommonMultiple => None,
            Modulo | Power | AnyRoot | Logarithm | Combinations | Permutations => Some(2),
            _ => Some(1),
        }
    }

    pub(crate) fn calculate(self, args: &[Value]) -> Calc<Value> {
        if self.arity().is_some_and(|n| args.len() != n) {
            return Err(OutOfDomain);
        }
        let first = args.first().ok_or(OutOfDomain)?;
        let second = || args.get(1).ok_or(OutOfDomain);
        let number = || first.number();
        let parts = || first.parts().ok_or(OutOfDomain);
        let answer = match self {
            SquareRoot => first.nth(&integer(2))?,
            CubeRoot => first.nth(&integer(3))?,
            AnyRoot => first.nth(second()?.number()?)?,
            Power => first.power(second()?)?,
            Factorial => first.factorial(1)?,
            Absolute if matches!(first, Infinity(_)) => Infinity(false),
            Absolute => Value::of(first.modulus()?),
            Re => Value::of(parts()?.0.clone()),
            Im => Value::of(parts()?.1.clone()),
            Conjugate => Finite(parts()?.0.clone(), parts()?.1.neg()),
            Argument => Value::of(first.argument()?),
            Sign if matches!(first, Infinity(_)) => {
                Value::int(if first.negative() { -1 } else { 1 })
            }
            Sign => Value::of(number()?.signum()),
            Truncate => Value::of(number()?.trunc()),
            Floor => Value::of(number()?.floor()),
            Ceiling => Value::of(number()?.ceil()),
            Round => Value::of(number()?.round()),
            Average => mean(args)?,
            Median | Minimum | Maximum => ordered(args, self)?,
            Sum => sum(args)?,
            Variance => variance(args)?,
            StandardDeviation => variance(args)?.nth(&integer(2))?,
            Hypotenuse => {
                let squares = args
                    .iter()
                    .map(|v| v.binary(v, Op::Mul))
                    .collect::<Calc<Vec<_>>>()?;
                sum(&squares)?.nth(&integer(2))?
            }
            Modulo => {
                let x = number()?;
                let y = second()?.number()?;
                Value::of(x.sub(y.mul(over(x, y)?.floor())))
            }
            NaturalLogarithm => first.logarithm()?,
            Logarithm => {
                let base = second()?;
                if base.is_zero() || *base == Value::int(1) {
                    return Err(OutOfDomain);
                }
                if let (Some(x), Some(y)) = (first.real(), base.real())
                    && x.is_positive()
                    && y.is_positive()
                {
                    Value::of(near_zero(ln(x)? / ln(y)?)?)
                } else {
                    first.logarithm()?.binary(&base.logarithm()?, Op::Div)?
                }
            }
            Exponential => crate::Constant::E.value().value.power(first)?,
            Sine | Cosine | Tangent | Cotangent | Secant | Cosecant => first.circular(self)?,
            ArcSine | ArcCosine | ArcTangent | ArcCotangent | ArcSecant | ArcCosecant => {
                first.inverse(self)?
            }
            HyperbolicSine
            | HyperbolicCosine
            | HyperbolicTangent
            | HyperbolicCotangent
            | InverseHyperbolicSine
            | InverseHyperbolicCosine
            | InverseHyperbolicTangent
            | InverseHyperbolicCotangent => first.hyperbolic(self)?,
            GreatestCommonDivisor | LeastCommonMultiple => {
                whole(args, self == GreatestCommonDivisor)?
            }
            Combinations | Permutations => pick(first, second()?, self == Permutations)?,
        };
        answer.check()?;
        Ok(answer)
    }
}
