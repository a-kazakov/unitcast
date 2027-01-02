//! A small polynomial over rational numbers. Monomials are products of powers
//! of π, e and prime roots. Whole powers of primes move into the coefficient.
//! An unknown or oversized intermediate stops the symbolic calculation.
use crate::scalar::{Op, Value, over};
use crate::{
    BigInt, Constant, Fraction, Function, Function::*, One, Scalar, Signed, ToPrimitive, Zero,
    integer,
};
use num_integer::Integer;
use std::cmp::Reverse;
use std::collections::BTreeMap;
use std::ops::{Add, Div, Mul, Neg, Sub};

const MAX_TERMS: usize = 8;
const MAX_BITS: u64 = 1000;
const MAX_DEGREE: u32 = 100;

#[derive(Default, Clone, PartialEq, Eq, PartialOrd, Ord, Debug)]
struct Monomial {
    pi: i32,
    e: i32,
    primes: BTreeMap<u32, Fraction>,
}

fn ratio(a: i64, b: i64) -> Fraction {
    Fraction::new(a.into(), b.into())
}

fn small(v: &Fraction) -> bool {
    v.numer().bits().max(v.denom().bits()) <= MAX_BITS
}

impl Monomial {
    fn degree(&self) -> Option<u32> {
        let mut degree = 1u32;
        for exp in self.primes.values() {
            let d = exp.denom().to_u32()?;
            if d > MAX_DEGREE {
                return None;
            }
            degree = degree.lcm(&d);
            if degree > MAX_DEGREE {
                return None;
            }
        }
        Some(degree)
    }

    fn normalize(mut self, mut coefficient: Fraction) -> Option<(Self, Fraction)> {
        if self.pi.unsigned_abs() > MAX_DEGREE || self.e.unsigned_abs() > MAX_DEGREE {
            return None;
        }
        self.degree()?;
        for (prime, part) in &mut self.primes {
            let whole = part.floor();
            if whole.is_zero() {
                continue;
            }
            let power = whole.numer().to_i32()?;
            if u64::from(power.unsigned_abs()) > MAX_BITS {
                return None;
            }
            coefficient = coefficient.mul(integer(i64::from(*prime)).pow(power));
            if !small(&coefficient) {
                return None;
            }
            *part = (&*part).sub(whole);
        }
        self.primes.retain(|_, exp| !exp.is_zero());
        Some((self, coefficient))
    }

    fn include(&mut self, prime: u32, exp: Fraction) {
        let slot = self.primes.entry(prime).or_default();
        *slot = (&*slot).add(exp);
    }

    fn times(&self, rhs: &Self) -> Option<Self> {
        let mut result = self.clone();
        result.pi = self.pi.checked_add(rhs.pi)?;
        result.e = self.e.checked_add(rhs.e)?;
        for (&prime, exp) in &rhs.primes {
            result.include(prime, exp.clone())
        }
        Some(result)
    }
    fn raised(&self, exp: &Fraction) -> Option<Self> {
        let raised = |n: i32| {
            let value = exp.mul(BigInt::from(n));
            if value.is_integer() {
                value.numer().to_i32()
            } else {
                None
            }
        };
        Some(Self {
            pi: raised(self.pi)?,
            e: raised(self.e)?,
            primes: self
                .primes
                .iter()
                .map(|(&p, value)| (p, value.mul(exp)))
                .collect(),
        })
    }

    fn include_factors(&mut self, n: &BigInt, sign: i64) -> Option<()> {
        if !n.is_positive() || n.bits() > MAX_BITS {
            return None;
        }
        let mut rest = n.clone();
        for p in 2u32..=1000 {
            if rest.is_one() {
                return Some(());
            }
            let divisor = BigInt::from(p);
            if rest < divisor.pow(2) {
                break;
            }
            let mut count = 0i64;
            while rest.is_multiple_of(&divisor) {
                rest = rest.div(&divisor);
                count = count.checked_add(sign)?;
            }
            if count != 0 {
                self.include(p, integer(count));
            }
        }
        if !rest.is_one() {
            self.include(rest.to_u32().filter(|&x| x < 1_000_000)?, integer(sign));
        }
        Some(())
    }
}

#[derive(Default, Clone, PartialEq, Eq, Debug)]
pub struct Exact(BTreeMap<Monomial, Fraction>);

impl Exact {
    fn term(key: Monomial, value: Fraction) -> Option<Self> {
        let (key, coefficient) = key.normalize(value)?;
        let mut result = Self::default();
        result.add_term(key, coefficient)?;
        Some(result)
    }
    fn rational(value: Fraction) -> Option<Self> {
        Self::term(Monomial::default(), value)
    }
    fn constant(c: Constant) -> Option<Self> {
        let mut key = Monomial::default();
        match c {
            Constant::Pi | Constant::Tau => key.pi = 1,
            Constant::E => key.e = 1,
            Constant::Phi => {
                return Self::sqrt(5)?
                    .plus(&Self::rational(integer(1))?)?
                    .scale(ratio(1, 2));
            }
            _ => return None,
        }
        Self::term(key, integer(if c == Constant::Tau { 2 } else { 1 }))
    }

    fn add_term(&mut self, key: Monomial, value: Fraction) -> Option<()> {
        if !small(&value) {
            return None;
        }
        let sum = self.0.remove(&key).unwrap_or_default().add(value);
        if !small(&sum) {
            return None;
        }
        if !sum.is_zero() {
            self.0.insert(key, sum);
        }
        (self.0.len() <= MAX_TERMS).then_some(())
    }
    fn share(&self, key: &Monomial) -> Option<Fraction> {
        match self.0.len() {
            0 => Some(integer(0)),
            1 => self.0.get(key).cloned(),
            _ => None,
        }
    }
    fn fraction(&self) -> Option<Fraction> {
        self.share(&Monomial::default())
    }
    fn plus(&self, other: &Self) -> Option<Self> {
        let mut sum = self.clone();
        for (key, value) in &other.0 {
            sum.add_term(key.clone(), value.clone())?;
        }
        Some(sum)
    }
    fn scale(&self, by: Fraction) -> Option<Self> {
        let mut result = Self::default();
        for (key, value) in &self.0 {
            result.add_term(key.clone(), value.mul(&by))?;
        }
        Some(result)
    }
    fn negative(&self) -> Option<Self> {
        self.scale(integer(-1))
    }
    fn times(&self, other: &Self) -> Option<Self> {
        let mut result = Self::default();
        for (a, x) in &self.0 {
            for (b, y) in &other.0 {
                let (key, value) = a.times(b)?.normalize(x.mul(y))?;
                result.add_term(key, value)?;
            }
        }
        Some(result)
    }
    fn inverse(&self) -> Option<Self> {
        let mut entries = self.0.iter();
        let (a, x) = entries.next()?;
        if self.0.len() == 1 {
            return Self::term(a.raised(&integer(-1))?, over(&integer(1), x).ok()?);
        }
        if self.0.len() != 2 {
            return None;
        }
        let (b, y) = entries.next()?;
        let conjugate = Self::term(a.clone(), x.clone())?.plus(&Self::term(b.clone(), y.neg())?)?;
        let denominator = self.times(&conjugate)?;
        if denominator.0.len() != 1 {
            return None;
        }
        conjugate.times(&denominator.inverse()?)
    }
    fn power(&self, power: &Fraction) -> Option<Self> {
        if self.0.is_empty() {
            return power.is_positive().then(Self::default);
        }
        if power.is_integer() {
            let n = power.numer().to_i32()?;
            if n.unsigned_abs() > MAX_DEGREE {
                return None;
            }
            let mut base = if n < 0 { self.inverse()? } else { self.clone() };
            let mut left = n.unsigned_abs();
            let mut result = Self::rational(Fraction::one())?;
            while left != 0 {
                if left.is_odd() {
                    result = result.times(&base)?;
                }
                left >>= 1;
                if left > 0 {
                    base = base.times(&base)?;
                }
            }
            return Some(result);
        }
        if self.0.len() != 1 {
            return None;
        }
        let (key, value) = self.0.first_key_value()?;
        let mut result = key.clone();
        result.include_factors(value.numer(), 1)?;
        result.include_factors(value.denom(), -1)?;
        Self::term(result.raised(power)?, Fraction::one())
    }
    fn sqrt(n: i64) -> Option<Self> {
        Self::rational(integer(n))?.power(&ratio(1, 2))
    }

    /// Diagnose symbolic evaluations against an independent approximation.
    pub fn estimate(&self) -> Option<f64> {
        self.0.iter().try_fold(0f64, |sum, (key, value)| {
            let mut product = value.to_f64()?
                * std::f64::consts::PI.powi(key.pi)
                * std::f64::consts::E.powi(key.e);
            for (&p, exp) in &key.primes {
                product *= f64::from(p).powf(exp.to_f64()?);
            }
            Some(sum + product)
        })
    }
}

// Multiples of π/60 with simple cosines in the first quadrant.
const STEPS: [i64; 9] = [0, 5, 10, 12, 15, 20, 24, 25, 30];
fn cosine(step: i64) -> Option<Exact> {
    let roots = |a, b, sign| {
        Exact::sqrt(a)?
            .plus(&Exact::sqrt(b)?.scale(integer(sign))?)?
            .scale(ratio(1, 4))
    };
    match step {
        0 => Exact::rational(integer(1)),
        5 => roots(6, 2, 1),
        10 => Exact::sqrt(3)?.scale(ratio(1, 2)),
        12 => roots(5, 1, 1),
        15 => Exact::sqrt(2)?.scale(ratio(1, 2)),
        20 => Exact::rational(ratio(1, 2)),
        24 => roots(5, 1, -1),
        25 => roots(6, 2, -1),
        30 => Some(Exact::default()),
        _ => None,
    }
}

fn circular(f: Function, angle: &Exact) -> Option<Exact> {
    let share = angle
        .share(&Monomial {
            pi: 1,
            ..Default::default()
        })?
        .mul(BigInt::from(60));
    if !share.is_integer() {
        return None;
    }
    let step = share.numer().mod_floor(&BigInt::from(120)).to_i64()?;
    let first = step.min(120i64.checked_sub(step)?);
    let x = first.min(60i64.checked_sub(first)?);
    let c = || cosine(x)?.scale(integer(if first > 30 { -1 } else { 1 }));
    let s = || cosine(30i64.checked_sub(x)?)?.scale(integer(if step > 60 { -1 } else { 1 }));
    match f {
        Sine => s(),
        Cosine => c(),
        Tangent => s()?.times(&c()?.inverse()?),
        Cotangent => c()?.times(&s()?.inverse()?),
        Secant => c()?.inverse(),
        Cosecant => s()?.inverse(),
        _ => None,
    }
}

fn inverse(f: Function, value: &Exact) -> Option<Exact> {
    let x = if matches!(f, ArcSecant | ArcCosecant) {
        value.inverse()?
    } else {
        value.clone()
    };
    let negative = x.negative()?;
    let tangent = matches!(f, ArcTangent | ArcCotangent);
    for step in STEPS {
        let known = if tangent {
            circular(
                Tangent,
                &Exact::constant(Constant::Pi)?.scale(ratio(step, 60))?,
            )
        } else {
            cosine(step)
        };
        let Some(found) = known else { continue };
        let shift = if x == found {
            step
        } else if negative == found {
            if tangent {
                step.checked_neg()?
            } else {
                60i64.checked_sub(step)?
            }
        } else {
            continue;
        };
        let result = if matches!(f, ArcSine | ArcCosecant | ArcCotangent) {
            30i64.checked_sub(shift)?
        } else {
            shift
        };
        return Exact::constant(Constant::Pi)?.scale(ratio(result, 60));
    }
    None
}

fn function(f: Function, args: &[Exact]) -> Option<Exact> {
    let first = args.first()?;
    let count = i64::try_from(args.len()).ok()?;
    let sum = || args.iter().try_fold(Exact::default(), |sum, v| sum.plus(v));
    let average = || sum()?.scale(ratio(1, count));
    match f {
        SquareRoot => first.power(&ratio(1, 2)),
        CubeRoot => first
            .power(&ratio(1, 3))
            .or_else(|| first.negative()?.power(&ratio(1, 3))?.negative()),
        AnyRoot => first.power(&over(&integer(1), &args.get(1)?.fraction()?).ok()?),
        Power => first.power(&args.get(1)?.fraction()?),
        Exponential => Exact::constant(Constant::E)?.power(&first.fraction()?),
        Sine | Cosine | Tangent | Cotangent | Secant | Cosecant => circular(f, first),
        ArcSine | ArcCosine | ArcTangent | ArcCotangent | ArcSecant | ArcCosecant => {
            inverse(f, first)
        }
        Sum => sum(),
        Average => average(),
        Hypotenuse => args
            .iter()
            .try_fold(Exact::default(), |sum, x| sum.plus(&x.times(x)?))?
            .power(&ratio(1, 2)),
        StandardDeviation if count >= 2 => {
            let offset = average()?.negative()?;
            args.iter()
                .try_fold(Exact::default(), |sum, x| {
                    let diff = x.plus(&offset)?;
                    sum.plus(&diff.times(&diff)?)
                })?
                .scale(ratio(1, count.checked_sub(1)?))?
                .power(&ratio(1, 2))
        }
        NaturalLogarithm
        | Logarithm
        | Argument
        | HyperbolicSine
        | HyperbolicCosine
        | HyperbolicTangent
        | HyperbolicCotangent
        | InverseHyperbolicSine
        | InverseHyperbolicCosine
        | InverseHyperbolicTangent
        | InverseHyperbolicCotangent => None,
        _ => {
            let plain = args
                .iter()
                .map(|x| Some(Value::of(x.fraction()?)))
                .collect::<Option<Vec<_>>>()?;
            Exact::rational(f.calculate(&plain).ok()?.real()?.clone())
        }
    }
}

/// The real and the imaginary part of an exact number.
#[derive(Default, Clone)]
struct Parts(Exact, Exact);

impl Parts {
    fn real(n: Exact) -> Self {
        Self(n, Exact::default())
    }
    fn as_real(&self) -> Option<&Exact> {
        self.1.0.is_empty().then_some(&self.0)
    }
    fn plus(&self, other: &Self) -> Option<Self> {
        Some(Self(self.0.plus(&other.0)?, self.1.plus(&other.1)?))
    }
    fn negative(&self) -> Option<Self> {
        Some(Self(self.0.negative()?, self.1.negative()?))
    }
    fn times(&self, other: &Self) -> Option<Self> {
        let (Self(a, b), Self(c, d)) = (self, other);
        Some(Self(
            a.times(c)?.plus(&b.times(d)?.negative()?)?,
            a.times(d)?.plus(&b.times(c)?)?,
        ))
    }
    /// The square of the absolute value.
    fn square(&self) -> Option<Exact> {
        self.0.times(&self.0)?.plus(&self.1.times(&self.1)?)
    }
    fn inverse(&self) -> Option<Self> {
        if let Some(real) = self.as_real() {
            return Some(Self::real(real.inverse()?));
        }
        let size = Self::real(self.square()?.inverse()?);
        Self(self.0.clone(), self.1.negative()?).times(&size)
    }
    /// e to the power of this number.
    fn exponential(&self) -> Option<Self> {
        let size = Exact::constant(Constant::E)?.power(&self.0.fraction()?)?;
        Self(circular(Cosine, &self.1)?, circular(Sine, &self.1)?).times(&Self::real(size))
    }
    fn power(&self, power: &Self) -> Option<Self> {
        if self.as_real() == Exact::constant(Constant::E).as_ref() {
            return power.exponential();
        }
        let power = power.as_real()?.fraction().filter(Fraction::is_integer)?;
        let count = power.numer().to_i32()?;
        if count.unsigned_abs() > MAX_DEGREE {
            return None;
        }
        let base = if count < 0 {
            self.inverse()?
        } else {
            self.clone()
        };
        let one = Self::real(Exact::rational(Fraction::one())?);
        (0..count.unsigned_abs()).try_fold(one, |product, _| product.times(&base))
    }
    fn function(f: Function, args: &[Self]) -> Option<Self> {
        let real = args.iter().map(|x| x.as_real().cloned());
        let real = real.collect::<Option<Vec<_>>>();
        if let Some(answer) = real.and_then(|args| function(f, &args)) {
            return Some(Self::real(answer));
        }
        let first = args.first()?;
        let root = |x: &Exact| x.power(&ratio(1, 2));
        match f {
            Re => Some(Self::real(first.0.clone())),
            Im => Some(Self::real(first.1.clone())),
            Conjugate => Some(Self(first.0.clone(), first.1.negative()?)),
            Sum | Average => {
                let sum = |parts: fn(&Self) -> &Exact| {
                    let parts = args.iter().map(parts).cloned().collect::<Vec<_>>();
                    function(f, &parts)
                };
                Some(Self(sum(|x| &x.0)?, sum(|x| &x.1)?))
            }
            Absolute if first.as_real().is_none() => Some(Self::real(root(&first.square()?)?)),
            SquareRoot => Some(Self(Exact::default(), root(&first.as_real()?.negative()?)?)),
            Exponential => first.exponential(),
            Power => first.power(args.get(1)?),
            _ => None,
        }
    }
}

impl Scalar {
    /// The exact value of a real number, even after complex intermediate steps.
    pub fn exact(&self) -> Option<Exact> {
        self.exact_parts()?.as_real().cloned()
    }

    fn exact_parts(&self) -> Option<Parts> {
        let Some(trace) = &self.trace else {
            let (real, imaginary) = self.parts()?;
            return Some(Parts(
                Exact::rational(real.clone())?,
                Exact::rational(imaginary.clone())?,
            ));
        };
        let args = trace
            .args
            .iter()
            .map(Self::exact_parts)
            .collect::<Option<Vec<_>>>()?;
        let answer = match trace.op {
            Op::Uncertain | Op::WithoutForm => return None,
            Op::Constant(c) => Parts::real(Exact::constant(c)?),
            Op::Add => args.first()?.plus(args.get(1)?)?,
            Op::Sub => args.first()?.plus(&args.get(1)?.negative()?)?,
            Op::Mul => args.first()?.times(args.get(1)?)?,
            Op::Div => args.first()?.times(&args.get(1)?.inverse()?)?,
            Op::Function(f) => Parts::function(f, &args)?,
            Op::Factorial(step) => {
                let value = Value::of(args.first()?.as_real()?.fraction()?);
                Parts::real(Exact::rational(
                    value.factorial(step).ok()?.real()?.clone(),
                )?)
            }
        };
        if self.flipped {
            answer.negative()
        } else {
            Some(answer)
        }
    }

    pub fn exact_fraction(&self) -> Option<Fraction> {
        self.exact()?.fraction()
    }
    pub fn exact_form(&self) -> Option<ExactForm> {
        ExactForm::from_number(&self.exact()?)
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExactForm {
    pub text: String,
    pub symbols: Vec<String>,
}

struct Term<'a> {
    monomial: &'a Monomial,
    coefficient: &'a Fraction,
    degree: u32,
    radicand: u32,
}

impl<'a> Term<'a> {
    fn new((monomial, coefficient): (&'a Monomial, &'a Fraction)) -> Option<Self> {
        let degree = monomial.degree()?;
        if degree > 4 || !(0..=3).contains(&monomial.pi) || !(0..=3).contains(&monomial.e) {
            return None;
        }
        let mut radicand = 1u32;
        for (&prime, part) in &monomial.primes {
            let power = part.mul(BigInt::from(degree)).numer().to_u32()?;
            radicand = radicand.checked_mul(prime.checked_pow(power)?)?;
        }
        Some(Self {
            monomial,
            coefficient,
            degree,
            radicand,
        })
    }
    fn sign_key(&self) -> (bool, u32, i32, Reverse<u32>) {
        (
            self.coefficient.is_negative(),
            self.degree,
            self.monomial.pi.saturating_add(self.monomial.e),
            Reverse(self.radicand),
        )
    }
    fn write(&self, symbols: &mut Vec<String>) -> String {
        let mut text = String::new();
        let magnitude = self.coefficient.numer().abs();
        if !magnitude.is_one() {
            symbols.push(magnitude.to_string());
            text.push_str(&magnitude.to_string());
        }
        for (name, power) in [("π", self.monomial.pi), ("e", self.monomial.e)] {
            if power > 0 {
                text.push_str(name);
                text.push_str(match power {
                    2 => "²",
                    3 => "³",
                    _ => "",
                });
                for _ in 0..power {
                    symbols.push(name.to_owned());
                }
            }
        }
        if self.degree > 1 {
            let root = match self.degree {
                2 => "√",
                3 => "∛",
                _ => "∜",
            };
            text.push_str(root);
            text.push_str(&self.radicand.to_string());
            symbols.extend([root.to_owned(), self.radicand.to_string()]);
        }
        if text.is_empty() {
            text.push('1')
        }
        text
    }
}

impl ExactForm {
    fn from_number(value: &Exact) -> Option<Self> {
        if !(1..=2).contains(&value.0.len()) {
            return None;
        }
        let mut terms = value.0.iter().map(Term::new).collect::<Option<Vec<_>>>()?;
        terms.sort_by_key(Term::sign_key);
        let first = terms.first()?.coefficient;
        let divisor = first.denom();
        let common = terms.iter().all(|t| t.coefficient.denom() == divisor);
        let mut size = if common {
            divisor.clone()
        } else {
            BigInt::one()
        };
        let mut has_symbols = false;
        for t in &terms {
            size = size.mul(t.coefficient.numer().abs()).mul(t.radicand);
            if !common {
                size = size.mul(t.coefficient.denom());
            }
            has_symbols |= t.degree > 1 || t.monomial.pi > 0 || t.monomial.e > 0;
        }
        if has_symbols {
            if size > BigInt::from(600) {
                return None;
            }
        } else {
            let weight = if terms.len() == 1 {
                first.abs().max(Fraction::one())
            } else {
                Fraction::one()
            };
            if weight.mul(size) > integer(240) {
                return None;
            }
        }
        let mut symbols = vec![];
        let mut text = String::new();
        let grouped = common && !divisor.is_one() && terms.len() > 1;
        if grouped {
            text.push('(')
        }
        for (i, t) in terms.iter().enumerate() {
            text.push_str(match (i == 0, t.coefficient.is_negative()) {
                (true, true) => "−",
                (true, false) => "",
                (false, true) => " − ",
                (false, false) => " + ",
            });
            text.push_str(&t.write(&mut symbols));
            if !common && !t.coefficient.denom().is_one() {
                let d = t.coefficient.denom().to_string();
                text.push('/');
                text.push_str(&d);
                symbols.push(d);
            }
        }
        if grouped {
            text.push(')')
        }
        if common && !divisor.is_one() {
            text.push('/');
            text.push_str(&divisor.to_string());
            symbols.push(divisor.to_string());
        }
        symbols.sort();
        Some(Self { text, symbols })
    }
}
