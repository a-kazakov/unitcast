//! The screen and the clipboard share a single rounding decision.
use crate::{BigInt, Error, Fraction, Scalar, Signed, Zero, ten};
use num_integer::Integer;
use std::ops::{Add, Mul, Neg};

/// The digits after the point of a number in another base.
const MAX_PLACES: usize = 40_000;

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

    /// With `places` digits after the separator, or as many as it takes to reach one that is not zero.
    pub fn digits(&self, value: &Fraction, radix: u32, places: usize) -> Result<String, Error> {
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
        let mut left = places;
        for _ in 0..MAX_PLACES {
            let (digit, rem) = rest.mul(radix).div_rem(value.denom());
            started |= !digit.is_zero();
            text.push_str(&digit.to_str_radix(radix));
            left = left.saturating_sub(1);
            if rem.is_zero() || (started && left == 0) {
                return Ok(text);
            }
            rest = rem;
        }
        Err(Error::TooLarge)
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
    /// The magnitude of the written digits, used to select the unit form.
    pub value: Fraction,
    /// True for the optional ten-decimal-places copy.
    pub decimals: bool,
}

impl NumberText {
    /// The beginning of a long number, for a menu.
    fn preview(&self, text: &str) -> String {
        if text.chars().count() <= 17 {
            return text.to_owned();
        }
        let prefix = text.chars().take(17).collect::<String>();
        format!("{}…", prefix.trim_end_matches(self.decimal))
    }

    /// The digits in another base that a hundred verified decimal digits determine.
    pub fn precise_digits(&self, number: &Scalar, radix: u32) -> Option<PreciseCopy> {
        let (value, _) = number.verified()?;
        let limit = ten(100);
        let powers = std::iter::successors(Some(BigInt::from(radix)), |n| Some(n.mul(radix)));
        let places = powers.take_while(|n| *n <= limit).count();
        // Zeros before the first digit do not affect the precision.
        let first =
            std::iter::successors(Some(value.numer().abs().mul(radix)), |n| Some(n.mul(radix)));
        let zeros = first.take(MAX_PLACES).take_while(|n| n < value.denom());
        let places = places.saturating_add(zeros.count());
        let text = self.digits(&value, radix, places).ok()?.replace('−', "-");
        let digits = text.trim_start_matches(['-', '0', self.decimal]);
        Some(PreciseCopy {
            shown: self.preview(&text),
            digits: digits.chars().filter(|c| *c != self.decimal).count(),
            value: value.abs(),
            decimals: false,
            text,
        })
    }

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
        let preview = self.preview(&text);
        PreciseCopy {
            text: format!("{sign}{text}{suffix}"),
            shown: format!("{sign}{preview}{suffix}"),
            digits: digits.coefficient.len(),
            value: digits.value(),
            decimals,
        }
    }

    /// The numbers of one answer with more digits than on the screen: with ten decimals, and
    /// with all digits or a hundred. Each list has every number, and one that the screen shows
    /// exactly stays as it is. A list that would repeat the screen or the other list is left out,
    /// and both are if the digits of a number are uncertain.
    pub fn precise(&self, numbers: &[(Scalar, Fraction)]) -> Vec<Vec<PreciseCopy>> {
        let longer = |(number, shown): &(Scalar, Fraction)| Longer::new(number, shown);
        let Some(numbers) = numbers.iter().map(longer).collect::<Option<Vec<_>>>() else {
            return vec![];
        };
        let values = |digits: fn(&Longer) -> &Digits| {
            let all = numbers.iter().map(|n| digits(n).value());
            all.collect::<Vec<_>>()
        };
        let list = |digits: fn(&Longer) -> &Digits, decimals| {
            let all = numbers
                .iter()
                .map(|n| self.copy(digits(n), n.negative, decimals));
            all.collect::<Vec<_>>()
        };
        let shown = values(|n| &n.shown);
        let short = values(|n| &n.short);
        let long = values(|n| &n.long);
        let mut lists = vec![];
        if short != shown && short != long {
            lists.push(list(|n| &n.short, true));
        }
        if long != shown {
            lists.push(list(|n| &n.long, false));
        }
        lists
    }
}

/// A number on the screen and its longer forms.
struct Longer {
    negative: bool,
    shown: Digits,
    short: Digits,
    long: Digits,
}

impl Longer {
    fn new(number: &Scalar, shown: &Fraction) -> Option<Self> {
        let (x, exact) = number.verified()?;
        let all = exact
            .then(|| terminating(&x))
            .flatten()
            .filter(|v| v.coefficient.len() <= 10_000);
        let long = all.unwrap_or_else(|| {
            let mut d = Digits::significant(&x, 100);
            let missing = 100usize.saturating_sub(d.coefficient.len());
            if missing < 20 && d.value() != *shown {
                d.coefficient.extend(std::iter::repeat_n('0', missing));
                d.places = d.places.saturating_add(count(missing));
            }
            d
        });
        let shown = terminating(shown)?;
        let short = Digits::new(&long.value(), long.places.min(shown.places.max(10))).trim();
        Some(Self {
            negative: x.is_negative(),
            shown,
            short,
            long,
        })
    }
}
