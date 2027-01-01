//! The screen and the clipboard share a single rounding decision.
use crate::{BigInt, Error, Fraction, Scalar, Signed, Zero, ten};
use num_integer::Integer;
use std::ops::{Add, Mul, Neg};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Precision {
    Plain,
    Quantity,
    Money,
    PreciousMoney,
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct WrittenNumber {
    pub text: String,
    pub plain: String,
    /// The magnitude of the digits on the screen, used to select the unit form.
    pub value: Fraction,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct NumberText {
    pub decimal: char,
    pub group: Option<char>,
}

fn count(size: usize) -> i32 {
    i32::try_from(size).unwrap_or(i32::MAX)
}
fn length(size: i32) -> usize {
    usize::try_from(size).unwrap_or_default()
}

/// Decimal exponent of the first nonzero digit, computed without a logarithm.
pub(crate) fn exponent(x: &Fraction) -> i32 {
    if x.is_zero() {
        return 0;
    }
    let a = x.numer().abs();
    let b = x.denom();
    let guess = count(a.to_string().len()).saturating_sub(count(b.to_string().len()));
    let below = if guess < 0 {
        a.mul(ten(guess.unsigned_abs())) < *b
    } else {
        a < b.mul(ten(guess.unsigned_abs()))
    };
    guess.saturating_sub(i32::from(below))
}

fn scaled(n: BigInt, places: i32) -> Fraction {
    let scale = ten(places.unsigned_abs());
    if places > 0 {
        Fraction::new(n, scale)
    } else {
        Fraction::from_integer(n.mul(scale))
    }
}

fn rounded_integer(x: &Fraction, places: i32) -> BigInt {
    let scale = ten(places.unsigned_abs());
    let (a, b) = if places >= 0 {
        (x.numer().abs().mul(scale), x.denom().clone())
    } else {
        (x.numer().abs(), x.denom().mul(scale))
    };
    let (q, r) = a.div_rem(&b);
    let rounded = if r.mul(2u8) >= b { q.add(1u8) } else { q };
    if x.is_negative() {
        rounded.neg()
    } else {
        rounded
    }
}

/// Round to a bounded decimal precision with ties away from zero.
pub fn significant(x: &Fraction, digits: i32) -> Fraction {
    let digits = digits.clamp(1, 10_000);
    let places = digits.saturating_sub(1).saturating_sub(exponent(x));
    scaled(rounded_integer(x, places), places)
}

/// Unsigned decimal coefficient and the number of places to its right.
struct Digits {
    coefficient: String,
    places: i32,
}
impl Digits {
    fn new(x: &Fraction, places: i32) -> Self {
        let raw = rounded_integer(&x.abs(), places).to_string();
        Self {
            coefficient: raw,
            places,
        }
    }
    fn significant(x: &Fraction, digits: i32) -> Self {
        Self::new(x, digits.saturating_sub(1).saturating_sub(exponent(x))).trim()
    }
    fn trim(mut self) -> Self {
        if self.coefficient == "0" {
            self.places = 0;
            return self;
        }
        let keep = self.coefficient.trim_end_matches('0').len();
        self.places = self
            .places
            .saturating_sub(count(self.coefficient.len().saturating_sub(keep)));
        self.coefficient.truncate(keep);
        self
    }
    fn value(&self) -> Fraction {
        scaled(
            BigInt::parse_bytes(self.coefficient.as_bytes(), 10).unwrap_or_default(),
            self.places,
        )
    }
    fn exponent(&self) -> i32 {
        count(self.coefficient.len())
            .saturating_sub(self.places)
            .saturating_sub(1)
    }
    fn scientific(&self) -> bool {
        !(-7..21).contains(&self.exponent())
    }
    fn render(&self, decimal: char, group: Option<char>, exp: i32) -> String {
        let whole_len = count(self.coefficient.len())
            .saturating_sub(self.places)
            .saturating_sub(exp);
        let cut = length(whole_len).min(self.coefficient.len());
        let mut whole = self.coefficient.get(..cut).unwrap_or_default().to_owned();
        if whole.is_empty() {
            whole.push('0')
        }
        whole.extend(std::iter::repeat_n(
            '0',
            length(whole_len).saturating_sub(cut),
        ));
        let mut text = String::new();
        for (i, digit) in whole.chars().enumerate() {
            if let Some(separator) = group
                && i != 0
                && whole.len().saturating_sub(i).is_multiple_of(3)
            {
                text.push(separator)
            }
            text.push(digit);
        }
        if let Some(part) = self.coefficient.get(cut..)
            && !part.is_empty()
        {
            text.push(decimal);
            text.extend(std::iter::repeat_n('0', length(whole_len.saturating_neg())));
            text.push_str(part);
        }
        text
    }
}

impl NumberText {
    pub fn write(
        &self,
        value: &Fraction,
        precision: Precision,
        step: Option<&Fraction>,
    ) -> WrittenNumber {
        use Precision::*;
        let x = value.abs();
        let work = Digits::significant(&x, 40);
        let scientific = work.scientific();
        let work_value = work.value();
        let written = match precision {
            _ if x.is_zero() => work,
            _ if scientific => {
                Digits::significant(&work_value, if precision == Plain { 10 } else { 6 })
            }
            Plain if x.is_integer() => work,
            Plain => Digits::significant(&work_value, 10),
            PreciousMoney => Digits::significant(&work_value, 6),
            Money if work.exponent() >= -1 => Digits::new(&work_value, 2),
            Quantity if work.coefficient.len() <= 6 => work,
            Quantity if work.exponent() >= -1 => Digits::new(&work_value, 2).trim(),
            _ => Digits::significant(&work_value, 3),
        };
        // The display never drops significant digits to the left of the
        // separator, even when rounding to a short precision would do so.
        let places = step
            .filter(|v| precision == Quantity && !v.is_zero())
            .map_or(0, |v| exponent(v).saturating_neg().max(0));
        let written = if !scientific && places > written.places {
            Digits::new(&work_value, places).trim()
        } else {
            written
        };
        let exp = if scientific { written.exponent() } else { 0 };
        let suffix = if scientific {
            format!("e{exp}")
        } else {
            String::new()
        };
        let (sign, plain) = if value.is_negative() {
            ("−", "-")
        } else {
            ("", "")
        };
        WrittenNumber {
            text: format!(
                "{sign}{}{suffix}",
                written.render(self.decimal, self.group, exp)
            ),
            plain: format!("{plain}{}{suffix}", written.render(self.decimal, None, exp)),
            value: written.value(),
        }
    }

    pub fn ungrouped(&self, value: &Fraction) -> String {
        let sign = if value.is_negative() { "−" } else { "" };
        format!(
            "{sign}{}",
            Digits::significant(value, 40).render(self.decimal, None, 0)
        )
    }

    pub fn digits(&self, value: &Fraction, radix: u32) -> Result<String, Error> {
        if !(2..=36).contains(&radix) {
            return Err(Error::OutOfDomain);
        }
        let (whole, mut rest) = value.numer().abs().div_rem(value.denom());
        let mut text = if value.is_negative() {
            "−".to_owned()
        } else {
            String::new()
        };
        text.push_str(&whole.to_str_radix(radix));
        if rest.is_zero() {
            return Ok(text);
        }
        text.push(self.decimal);
        let mut started = !whole.is_zero();
        for place in 0..40_000 {
            let (digit, rem) = rest.mul(radix).div_rem(value.denom());
            started |= !digit.is_zero();
            text.push_str(&digit.to_str_radix(radix));
            if rem.is_zero() || (started && place >= 11) {
                return Ok(text);
            }
            rest = rem;
        }
        Err(Error::TooLarge)
    }

    /// A component obtained entirely by rational operations can be
    /// compared exactly even when its last digit is far below the display
    /// precision. Only approximate calculations need a noise tolerance.
    pub fn complex_rounded(&self, value: &Scalar) -> bool {
        value.parts().is_some_and(|(real, imaginary)| {
            [real, imaginary].into_iter().any(|part| {
                let shown = self.write(part, Precision::Plain, None).value;
                let size = part.abs();
                if value.trace.is_none() {
                    size != shown
                } else {
                    std::ops::Sub::sub(&size, shown).abs().mul(ten(12)) > size
                }
            })
        })
    }

    pub fn scalar(&self, value: &Scalar, before_unit: bool) -> String {
        let cleaned = value.value.cleaned();
        let Some((a, b)) = cleaned.parts() else {
            return if value.is_negative() { "−∞" } else { "∞" }.to_owned();
        };
        let part = |x: &Fraction| self.write(x, Precision::Plain, None).text;
        if b.is_zero() {
            return part(a);
        }
        let im = match part(&b.abs()).as_str() {
            "1" => "i".to_owned(),
            v => format!("{v}i"),
        };
        let sign = if b.is_negative() { "−" } else { "+" };
        if a.is_zero() {
            return format!("{}{im}", if b.is_negative() { sign } else { "" });
        }
        let text = format!("{} {sign} {im}", part(a));
        if before_unit {
            format!("({text})")
        } else {
            text
        }
    }
}

/// A terminating decimal has no prime factors except two and five below
/// the fraction bar. Strip large powers of five together for long copies.
fn terminating(value: &Fraction) -> Option<Digits> {
    use std::ops::{Div, Shr};
    let d = value.denom();
    let twos = u32::try_from(d.trailing_zeros()?).ok()?;
    let mut rest = d.shr(twos);
    let mut fives = 0u32;
    for size in [256u32, 16, 1] {
        if rest == BigInt::from(1) {
            break;
        }
        let factor = BigInt::from(5).pow(size);
        while rest.is_multiple_of(&factor) {
            rest = rest.div(&factor);
            fives = fives.checked_add(size)?;
        }
    }
    if rest != BigInt::from(1) {
        return None;
    }
    let places = i32::try_from(twos.max(fives)).ok()?;
    Some(Digits::new(value, places).trim())
}

pub fn finite_decimal(value: &Fraction) -> Option<String> {
    let sign = if value.is_negative() { "-" } else { "" };
    Some(format!(
        "{sign}{}",
        terminating(value)?.render('.', None, 0)
    ))
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct PreciseCopy {
    pub text: String,
    pub shown: String,
    pub digits: usize,
    /// True for the optional ten-decimal-places copy.
    pub decimals: bool,
}

impl NumberText {
    fn copy(&self, digits: &Digits, negative: bool, decimals: bool) -> PreciseCopy {
        let sign = if negative { "-" } else { "" };
        let exp = if digits.scientific() {
            digits.exponent()
        } else {
            0
        };
        let suffix = if exp == 0 {
            String::new()
        } else {
            format!("e{exp}")
        };
        let text = digits.render(self.decimal, None, exp);
        let preview = if text.chars().count() > 17 {
            let prefix = text.chars().take(17).collect::<String>();
            format!("{}…", prefix.trim_end_matches(self.decimal))
        } else {
            text.clone()
        };
        PreciseCopy {
            text: format!("{sign}{text}{suffix}"),
            shown: format!("{sign}{preview}{suffix}"),
            digits: digits.coefficient.len(),
            decimals,
        }
    }

    pub fn precise(&self, number: &Scalar, shown: &Fraction) -> Vec<PreciseCopy> {
        let Some((x, exact)) = number.verified() else {
            return vec![];
        };
        let digits = if let Some(d) = exact
            .then(|| terminating(&x))
            .flatten()
            .filter(|v| v.coefficient.len() <= 10_000)
        {
            d
        } else {
            let mut d = Digits::significant(&x, 100);
            let missing = 100usize.saturating_sub(d.coefficient.len());
            if missing < 20 {
                d.coefficient.extend(std::iter::repeat_n('0', missing));
                d.places = d.places.saturating_add(count(missing));
            }
            d
        };
        let magnitude = digits.value();
        if magnitude == *shown {
            return vec![];
        }
        let mut copies = vec![];
        if digits.places > 10 && terminating(shown).is_some_and(|v| v.places <= 10) {
            let short = Digits::new(&magnitude, 10).trim();
            if short.value() != *shown {
                copies.push(self.copy(&short, x.is_negative(), true));
            }
        }
        copies.push(self.copy(&digits, x.is_negative(), false));
        copies
    }
}
