//! Binary fixed point for replaying the few expressions which need more than
//! screen precision. The scale includes guard bits consumed by the series.
use crate::scalar::{Calc, over};
use crate::text::significant;
use crate::{BigInt, Error::*, Fraction, One, Signed, ToPrimitive, Zero, integer};
use std::cell::OnceCell;
use std::ops::{Add, Div, Mul, Neg, Shl, Shr, Sub};

pub(super) struct Fixed {
    bits: u32,
    one: BigInt,
    digits: i32,
    pi: OnceCell<BigInt>,
    log_two: OnceCell<BigInt>,
}

impl Fixed {
    pub fn new(digits: u32) -> Calc<Self> {
        if !(20..=1280).contains(&digits) {
            return Err(TooLarge);
        }
        let bits = digits
            .saturating_mul(3322)
            .saturating_div(1000)
            .saturating_add(120);
        Ok(Self {
            bits,
            one: BigInt::one().shl(bits),
            digits: i32::try_from(digits).map_err(|_| TooLarge)?,
            pi: OnceCell::new(),
            log_two: OnceCell::new(),
        })
    }

    fn fixed(&self, x: &Fraction) -> BigInt {
        x.numer().shl(self.bits).div(x.denom())
    }
    fn rational(&self, x: BigInt) -> Fraction {
        // The denominator is a power of two. Removing common factors
        // only takes counting low zero bits, even at full precision.
        let bits = u64::from(self.bits);
        let cancel = x.trailing_zeros().unwrap_or(bits).min(bits);
        Fraction::new_raw(
            x.shr(cancel),
            BigInt::one().shl(bits.saturating_sub(cancel)),
        )
    }
    fn product(&self, x: &BigInt, y: &BigInt) -> BigInt {
        x.mul(y).shr(self.bits)
    }
    fn quotient(&self, x: &BigInt, y: &BigInt) -> Calc<BigInt> {
        if y.is_zero() {
            return Err(OutOfDomain);
        }
        Ok(x.shl(self.bits).div(y))
    }

    /// Series for atan(1/n) and atanh(1/n) with integer n > 1.
    fn parts(&self, n: u32, alternate: bool) -> BigInt {
        let mut term = self.one.clone().div(n);
        let divisor = n.saturating_mul(n);
        let mut sum = term.clone();
        for i in (3u32..=self.bits).step_by(2) {
            term = term.div(divisor);
            if term.is_zero() {
                break;
            }
            if alternate {
                term = term.neg()
            }
            sum = sum.add((&term).div(i));
        }
        sum
    }

    fn pi_bits(&self) -> &BigInt {
        // Machin's identity.
        self.pi.get_or_init(|| {
            self.parts(5, true)
                .mul(16u8)
                .sub(self.parts(239, true).mul(4u8))
        })
    }
    fn log_two(&self) -> &BigInt {
        self.log_two.get_or_init(|| {
            self.parts(26, false)
                .mul(18u8)
                .sub(self.parts(4801, false).mul(2u8))
                .add(self.parts(8749, false).mul(8u8))
        })
    }

    pub fn pi(&self) -> Fraction {
        self.rational(self.pi_bits().clone())
    }

    fn exp_series(&self, x: &BigInt) -> BigInt {
        if x.is_zero() {
            return self.one.clone();
        }
        // Each halving saves a bit per term. Balance the shorter series
        // against the same number of squarings, at most 66 of 120 guard bits.
        let halves = self.bits.isqrt();
        let small = x.shr(halves);
        let mut result = self.one.clone();
        let mut term = self.one.clone();
        for i in 1..=self.bits {
            term = self.product(&term, &small).div(i);
            if term.is_zero() {
                break;
            }
            result = result.add(&term);
        }
        for _ in 0..halves {
            result = self.product(&result, &result);
        }
        result
    }

    /// e^x = 2^k × e^(x − k ln 2). The remainder stays below one.
    pub fn exp(&self, x: &Fraction) -> Calc<Fraction> {
        if x.abs() > integer(11513) {
            return Err(TooLarge);
        }
        let raw = self.fixed(x);
        let log_two = self.log_two();
        if log_two.is_zero() {
            return Err(OutOfDomain);
        }
        let k = (&raw).div(log_two).to_i32().ok_or(TooLarge)?;
        let remainder = raw.sub(log_two.mul(k));
        let value = self.exp_series(&remainder);
        Ok(if k < 0 {
            Fraction::new(value, (&self.one).shl(k.unsigned_abs()))
        } else {
            self.rational(value.shl(k.unsigned_abs()))
        })
    }

    /// Halley's method triples the number of correct digits per iteration.
    pub fn ln(&self, x: &Fraction) -> Calc<Fraction> {
        if !x.is_positive() {
            return Err(OutOfDomain);
        }
        let mut shift = i32::try_from(x.numer().bits())
            .map_err(|_| TooLarge)?
            .checked_sub(i32::try_from(x.denom().bits()).map_err(|_| TooLarge)?)
            .ok_or(TooLarge)?;
        let mut scaled = if shift >= 0 {
            x.numer()
                .shl(self.bits)
                .div(x.denom().shl(shift.unsigned_abs()))
        } else {
            x.numer()
                .shl(self.bits.saturating_add(shift.unsigned_abs()))
                .div(x.denom())
        };
        if scaled > (&self.one).mul(3u8).div(2u8) {
            scaled = scaled.div(2u8);
            shift = shift.saturating_add(1);
        }
        let mut answer = BigInt::zero();
        let mut accuracy = 1u32;
        while accuracy < self.bits {
            let approx = self.exp_series(&answer);
            let change =
                self.quotient(&(&scaled).sub(&approx).mul(2u8), &(&scaled).add(&approx))?;
            if change.is_zero() {
                break;
            }
            answer = answer.add(change);
            accuracy = accuracy.saturating_mul(3);
        }
        Ok(self.rational(answer.add(self.log_two().mul(shift))))
    }

    pub fn sin_cos(&self, x: &Fraction) -> Calc<(Fraction, Fraction)> {
        let angle = self.fixed(x);
        let quarter = self.pi_bits().div(2u8);
        if quarter.is_zero() {
            return Err(OutOfDomain);
        }
        // Round to the nearest quadrant, taking signed ties away from zero.
        let count = (&angle)
            .add(angle.signum().mul((&quarter).div(2u8)))
            .div(&quarter);
        let halves = self.bits.isqrt().div_ceil(2);
        let rest = angle.sub((&count).mul(quarter)).shr(halves);
        let square = self.product(&rest, &rest).neg();
        let series = |mut term: BigInt, start: u32| {
            let mut sum = term.clone();
            for n in (start..=self.bits).step_by(2) {
                term = self
                    .product(&term, &square)
                    .div(n.saturating_mul(n.saturating_add(1)));
                if term.is_zero() {
                    break;
                }
                sum = sum.add(&term);
            }
            sum
        };
        // The two series advance by two powers per term. Restore the
        // reduced angle with the double-angle formulas.
        let mut sine = series(rest, 2);
        let mut cosine = series(self.one.clone(), 1);
        for _ in 0..halves {
            (sine, cosine) = (
                self.product(&sine, &cosine).shl(1u32),
                (&self.one).sub(self.product(&sine, &sine).shl(1u32)),
            );
        }
        let sine = self.rational(sine);
        let cosine = self.rational(cosine);
        use num_integer::Integer;
        Ok(match count.mod_floor(&BigInt::from(4)).to_u32() {
            Some(0) => (sine, cosine),
            Some(1) => (cosine, sine.neg()),
            Some(2) => (sine.neg(), cosine.neg()),
            _ => (cosine.neg(), sine),
        })
    }

    fn atan(&self, ratio: &Fraction) -> Calc<Fraction> {
        let mut x = self.fixed(ratio);
        for _ in 0..4 {
            let norm = (&self.one).add(self.product(&x, &x)).shl(self.bits);
            if norm.is_negative() {
                return Err(OutOfDomain);
            }
            x = self.quotient(&x, &(&self.one).add(norm.sqrt()))?;
        }
        let square = self.product(&x, &x).neg();
        let mut term = x.clone();
        for k in (3u32..=self.bits).step_by(2) {
            term = self.product(&term, &square);
            if term.is_zero() || term == BigInt::from(-1) {
                break;
            }
            x = x.add((&term).div(k));
        }
        Ok(self.rational(x.shl(4u32)))
    }

    pub fn angle(&self, y: &Fraction, x: &Fraction) -> Calc<Fraction> {
        let sign = if y.is_negative() { -1 } else { 1 };
        if x.is_zero() {
            return Ok(if y.is_zero() {
                integer(0)
            } else {
                self.pi().mul(BigInt::from(sign)).div(BigInt::from(2))
            });
        }
        if y.abs() > x.abs() {
            return Ok(self
                .pi()
                .mul(BigInt::from(sign))
                .div(BigInt::from(2))
                .sub(self.atan(&over(x, y)?)?));
        }
        let angle = self.atan(&over(y, x)?)?;
        if x.is_negative() {
            Ok(angle.add(self.pi().mul(BigInt::from(sign))))
        } else {
            Ok(angle)
        }
    }

    pub fn rounded(&self, x: &Fraction) -> Fraction {
        significant(x, self.digits)
    }
    pub fn near_zero(&self, x: &Fraction) -> Fraction {
        let value = self.fixed(x);
        if value.abs().bits() < 118 {
            integer(0)
        } else {
            self.rounded(x)
        }
    }
}
