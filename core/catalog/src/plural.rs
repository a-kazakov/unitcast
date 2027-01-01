//! CLDR rules in the calendar tables. The operands describe the decimal
//! actually shown (no trailing zeroes), not a floating-point approximation.
use crate::{MalformedTable, Result, list, words::Entry};
use std::ops::{Mul, Rem};
use unitcast_number::{BigInt, Fraction, Signed, ToPrimitive, Zero, integer};
use unitcast_parser::UnitPlace;

#[derive(Clone)]
struct Relation {
    operand: &'static str,
    modulus: Option<u64>,
    equal: bool,
    ranges: Vec<(u64, u64)>,
}

impl Relation {
    fn parse(source: &'static str) -> Result<Self> {
        let mut terms = source.split_ascii_whitespace();
        let operand = terms.next().ok_or(MalformedTable)?;
        let mut sign = terms.next().ok_or(MalformedTable)?;
        let mut modulus = None;
        if sign == "%" {
            modulus = Some(
                terms
                    .next()
                    .and_then(|n| n.parse().ok())
                    .filter(|m| *m > 0)
                    .ok_or(MalformedTable)?,
            );
            sign = terms.next().ok_or(MalformedTable)?;
        }
        let ranges = list(terms.next().ok_or(MalformedTable)?)
            .map(|pair| {
                let (first, last) = pair.split_once("..").unwrap_or((pair, pair));
                Ok((
                    first.parse().map_err(|_| MalformedTable)?,
                    last.parse().map_err(|_| MalformedTable)?,
                ))
            })
            .collect::<Result<Vec<_>>>()?;
        Ok(Self {
            operand,
            modulus,
            equal: sign == "=",
            ranges,
        })
    }
    fn holds(&self, x: &Operands) -> bool {
        if self.operand == "n" && x.places > 0 {
            return !self.equal;
        }
        let value = match self.operand {
            "n" | "i" => x.whole,
            "f" | "t" => x.fraction,
            "v" | "w" => x.places,
            _ => 0,
        };
        let rest = self
            .modulus
            .and_then(|m| value.checked_rem(m))
            .unwrap_or(value);
        self.ranges.iter().any(|(a, b)| (*a..=*b).contains(&rest)) == self.equal
    }
}

#[derive(Clone)]
pub(crate) struct Rules(Vec<(&'static str, Vec<Vec<Relation>>)>);

impl Rules {
    pub fn parse(entries: &[Entry]) -> Result<Self> {
        let mut rules = Vec::new();
        for entry in entries.iter().filter(|e| e.key == "plural") {
            let alternatives = entry
                .text
                .split(" or ")
                .map(|group| group.split(" and ").map(Relation::parse).collect())
                .collect::<Result<_>>()?;
            rules.push((entry.arg, alternatives));
        }
        Ok(Self(rules))
    }
    fn category(&self, number: &Fraction) -> &'static str {
        if self.0.is_empty() {
            return "other";
        }
        let x = Operands::of(number);
        self.0
            .iter()
            .find(|(_, alternatives)| {
                alternatives
                    .iter()
                    .any(|group| group.iter().all(|part| part.holds(&x)))
            })
            .map_or("other", |(name, _)| *name)
    }
}

struct Operands {
    whole: u64,
    fraction: u64,
    places: u64,
}

/// All moduli in the tables divide one million. Retain the final decimal
/// places of very large integers, without making them look like small ones.
fn compact(n: &BigInt) -> u64 {
    n.to_u64().unwrap_or_else(|| {
        n.rem(1_000_000u64)
            .to_u64()
            .unwrap_or_default()
            .saturating_add(1_000_000)
    })
}

impl Operands {
    fn of(number: &Fraction) -> Self {
        let whole = compact(&number.to_integer().abs());
        if number.is_integer() {
            return Self {
                whole,
                fraction: 0,
                places: 0,
            };
        }
        let digits = fraction_digits(&number.abs(), 128);
        let fraction = BigInt::parse_bytes(digits.as_bytes(), 10)
            .map(|n| compact(&n))
            .unwrap_or_default();
        Self {
            whole,
            fraction,
            places: digits.len() as u64,
        }
    }
}

fn fraction_digits(number: &Fraction, limit: usize) -> String {
    let mut digits = String::new();
    let mut fraction = number.fract();
    while !fraction.is_zero() && digits.len() < limit {
        let shifted = fraction.mul(integer(10));
        digits.push_str(&shifted.to_integer().to_string());
        fraction = shifted.fract();
    }
    digits
}

/// Every stated length is a positive finite decimal before its written divisor.
pub(crate) fn length_number(value: &Fraction) -> String {
    let digits = fraction_digits(value, 100);
    let whole = value.to_integer();
    if digits.is_empty() {
        whole.to_string()
    } else {
        format!("{whole}.{digits}")
    }
}

#[derive(Clone, Copy, Debug)]
pub(crate) struct Forms(pub &'static str);
impl Forms {
    fn entries(&self) -> impl DoubleEndedIterator<Item = (&'static str, &'static str)> + use<> {
        self.0
            .split(';')
            .map(|field| field.split_once('=').unwrap_or(("other", field)))
    }
    pub fn all(&self) -> impl Iterator<Item = &'static str> + use<> {
        let mut seen = Vec::new();
        self.entries().map(|(_, form)| form).filter(move |form| {
            if seen.contains(form) {
                false
            } else {
                seen.push(*form);
                true
            }
        })
    }
    fn get(&self, key: &str) -> Option<&'static str> {
        self.entries()
            .rev()
            .find(|(k, _)| *k == key)
            .map(|(_, v)| v)
    }
    pub fn usual(&self) -> &'static str {
        self.get("other")
            .or_else(|| self.entries().next_back().map(|(_, v)| v))
            .unwrap_or("")
    }
    pub fn at(&self, place: UnitPlace<'_>, rules: &Rules) -> &'static str {
        if !self.0.contains('=') {
            return self.0;
        }
        let category = match place {
            UnitPlace::Alone => "alone",
            UnitPlace::Each => {
                if let Some(each) = self.get("each") {
                    return each;
                }
                rules.category(&integer(1))
            }
            UnitPlace::After(n) => rules.category(n.unwrap_or(&integer(100))),
        };
        self.get(category).unwrap_or_else(|| self.usual())
    }
}
