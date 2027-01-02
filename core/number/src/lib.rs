#![forbid(unsafe_code)]
//! Exact rational arithmetic and the mathematical operations of a query.
pub mod roman;

pub use num_bigint::BigInt;
pub use num_rational::BigRational as Fraction;
pub use num_traits::{CheckedDiv, One, Signed, ToPrimitive, Zero};
use std::ops::{Mul, Neg};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Error {
    InvalidNumber,
    OutOfDomain,
    TooLarge,
    Undefined,
}

macro_rules! keys {
    ($name:ident { $($key:ident),+ $(,)? }) => {
        #[derive(Debug, Copy, Clone, PartialEq, Eq, Hash, PartialOrd, Ord)]
        pub enum $name { $($key),+ }

        impl $name {
            pub const ALL: &'static [Self] = &[$(Self::$key),+];
        }

        impl std::str::FromStr for $name {
            type Err = Error;
            fn from_str(name: &str) -> Result<Self, Error> {
                match name {
                    $(stringify!($key) => Ok(Self::$key),)+
                    _ => Err(Error::InvalidNumber),
                }
            }
        }
    };
}

keys!(Constant {
    Pi,
    Tau,
    E,
    Phi,
    ImaginaryUnit,
    Infinity
});
keys!(Function {
    SquareRoot,
    CubeRoot,
    Absolute,
    Re,
    Im,
    Conjugate,
    Argument,
    Sign,
    Truncate,
    Floor,
    Ceiling,
    Round,
    Average,
    Median,
    Sum,
    Minimum,
    Maximum,
    StandardDeviation,
    Variance,
    Hypotenuse,
    Modulo,
    Power,
    AnyRoot,
    Factorial,
    NaturalLogarithm,
    Logarithm,
    Exponential,
    Sine,
    Cosine,
    Tangent,
    Cotangent,
    Secant,
    Cosecant,
    ArcSine,
    ArcCosine,
    ArcTangent,
    ArcCotangent,
    ArcSecant,
    ArcCosecant,
    HyperbolicSine,
    HyperbolicCosine,
    HyperbolicTangent,
    HyperbolicCotangent,
    InverseHyperbolicSine,
    InverseHyperbolicCosine,
    InverseHyperbolicTangent,
    InverseHyperbolicCotangent,
    GreatestCommonDivisor,
    LeastCommonMultiple,
    Combinations,
    Permutations,
});

pub fn integer(value: i64) -> Fraction {
    Fraction::from_integer(value.into())
}

/// Multiply reduced fractions. After cross-cancellation no factor can
/// divide both products, so a further reduction of the result is redundant.
pub fn product(a: &Fraction, b: &Fraction) -> Fraction {
    use num_integer::Integer;
    use std::ops::{Div, Rem};

    fn cancel(x: &BigInt, y: &BigInt) -> (BigInt, BigInt) {
        if x.is_one() || y.is_one() {
            return (x.clone(), y.clone());
        }
        // A long product often meets a small factor. Start the gcd on
        // the remainder to keep its operands comparable in size.
        let common = if x.bits() > y.bits() {
            x.rem(y).gcd(y)
        } else {
            y.rem(x).gcd(x)
        };
        if common.is_one() {
            (x.clone(), y.clone())
        } else {
            (x.div(&common), y.div(&common))
        }
    }

    if a.is_zero() || b.is_zero() {
        return Fraction::zero();
    }
    let (an, bd) = cancel(a.numer(), b.denom());
    let (bn, ad) = cancel(b.numer(), a.denom());
    Fraction::new_raw(an.mul(bn), ad.mul(bd))
}

/// Divide reduced fractions, preserving the sign in the numerator.
pub fn quotient(a: &Fraction, b: &Fraction) -> Option<Fraction> {
    (!b.is_zero()).then(|| product(a, &b.recip()))
}

fn ten(power: u32) -> BigInt {
    BigInt::from(10u8).pow(power)
}

/// Parses a normalized decimal literal, including a signed decimal exponent.
pub fn decimal(text: &str) -> Result<Fraction, Error> {
    if text.len() > 20_000 {
        return Err(Error::TooLarge);
    }
    let (body, exp) = match text.split_once(['e', 'E']) {
        None => (text, 0),
        Some((body, exp)) => (body, exp.parse::<i32>().map_err(|_| Error::InvalidNumber)?),
    };
    let digits = body.strip_prefix(['-', '+']).unwrap_or(body);
    let (whole, part) = digits.split_once('.').unwrap_or((digits, ""));
    if !whole
        .bytes()
        .chain(part.bytes())
        .all(|d| d.is_ascii_digit())
    {
        return Err(Error::InvalidNumber);
    }
    let size = whole.len().saturating_add(part.len());
    if size == 0 {
        return Err(Error::InvalidNumber);
    }
    let power = exp.saturating_sub(i32::try_from(part.len()).map_err(|_| Error::TooLarge)?);
    if size > 20_000 || power.unsigned_abs() > 100_000 {
        return Err(Error::TooLarge);
    }
    let mut n =
        BigInt::parse_bytes(format!("{whole}{part}").as_bytes(), 10).ok_or(Error::InvalidNumber)?;
    if body.starts_with('-') {
        n = n.neg();
    }
    let scale = ten(power.unsigned_abs());
    Ok(if power < 0 {
        Fraction::new(n, scale)
    } else {
        Fraction::from_integer(n.mul(scale))
    })
}

/// The shared approximation used for all catalog factors and screen calculations.
pub fn pi() -> Fraction {
    decimal("3.14159265358979323846264338327950288419716939937510582097494459").unwrap_or_default()
}

mod functions;
mod scalar;
mod text;
pub use scalar::Scalar;
pub use text::{NumberText, Precision, WrittenNumber};
pub use text::{finite_decimal, significant};
mod exact;
pub use exact::{Exact, ExactForm};
mod extended;
mod fixed;
pub use text::PreciseCopy;
