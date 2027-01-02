//! Unit factors are products of rational numbers with symbolic powers of π.
//! Resolving references in dependency order avoids recursion on malformed data.
use crate::{Catalog, Factor, MalformedTable, Result, Turning};
use std::{collections::BTreeMap, ops::Mul};
use unitcast_number::{CheckedDiv, Error, Fraction, One, Scalar, Zero, decimal, integer, pi};

#[derive(Debug, Clone)]
pub struct Scale {
    pub without_pi: Fraction,
    pub power_of_pi: i32,
    pub shift: Fraction,
    pub currency: Option<String>,
    pub factor: Fraction,
}

impl Scale {
    fn one() -> Self {
        Self {
            without_pi: Fraction::one(),
            power_of_pi: 0,
            shift: Fraction::zero(),
            currency: None,
            factor: Fraction::one(),
        }
    }
    pub fn factor_with(&self, circle: &Fraction) -> Fraction {
        if self.power_of_pi == 0 {
            self.without_pi.clone()
        } else {
            self.without_pi.clone().mul(circle.pow(self.power_of_pi))
        }
    }
    pub(crate) fn prefixed(&self, prefix: &Fraction) -> Result<Self> {
        let factor = self.factor.clone().mul(prefix);
        Ok(Self {
            without_pi: if self.power_of_pi == 0 {
                factor.clone()
            } else {
                (&self.without_pi).mul(prefix)
            },
            shift: if self.shift.is_zero() {
                Fraction::zero()
            } else {
                self.shift.checked_div(prefix).ok_or(MalformedTable)?
            },
            factor,
            power_of_pi: self.power_of_pi,
            currency: self.currency.clone(),
        })
    }
}

/// Separate the multiplicative scale and the optional affine shift. Other
/// units reference only the magnitude, as a product has no zero of its own.
fn read(
    formula: &str,
    known: &BTreeMap<String, Scale>,
    circle: &Fraction,
    circle_name: &str,
) -> Result<Option<Scale>> {
    let (mut body, shift) = formula.split_once('+').unwrap_or((formula, "0"));
    let mut out = Scale::one();
    out.shift = decimal(shift).map_err(|_| MalformedTable)?;
    let mut divide = false;
    loop {
        let end = body.find(['*', '/']).unwrap_or(body.len());
        let (term, rest) = body.split_at_checked(end).ok_or(MalformedTable)?;
        let mut power = 0;
        let factor = if let Some(size) = known.get(term) {
            out.currency = out.currency.or_else(|| size.currency.clone());
            power = size.power_of_pi;
            size.without_pi.clone()
        } else if term == circle_name {
            power = 1;
            Fraction::one()
        } else if let Ok(number) = decimal(term) {
            number
        } else {
            return Ok(None);
        };
        if factor <= Fraction::zero() {
            return Err(MalformedTable);
        }
        if divide {
            out.without_pi = out.without_pi.checked_div(&factor).ok_or(MalformedTable)?;
            out.power_of_pi = out.power_of_pi.checked_sub(power).ok_or(MalformedTable)?;
        } else {
            out.without_pi = out.without_pi.mul(factor);
            out.power_of_pi = out.power_of_pi.checked_add(power).ok_or(MalformedTable)?;
        }
        if rest.is_empty() {
            break;
        }
        divide = rest.starts_with('/');
        body = rest.get(1..).ok_or(MalformedTable)?;
    }
    out.factor = out.factor_with(circle);
    Ok(Some(out))
}

pub(crate) fn resolve<'a>(
    formulas: impl Iterator<Item = (&'a str, &'a str)>,
    currencies: &[String],
    circle: &Fraction,
) -> Result<BTreeMap<String, Scale>> {
    let mut known = BTreeMap::new();
    for id in currencies {
        known.insert(
            id.clone(),
            Scale {
                currency: Some(id.clone()),
                ..Scale::one()
            },
        );
    }
    let mut todo: Vec<_> = formulas.collect();
    let circle_name = crate::role("circle-constant")?;
    while !todo.is_empty() {
        let before = todo.len();
        let mut next = Vec::new();
        for (id, formula) in todo {
            if let Some(scale) = read(formula, &known, circle, circle_name)? {
                if known.insert(id.into(), scale).is_some() {
                    return Err(MalformedTable);
                }
            } else {
                next.push((id, formula));
            }
        }
        if next.len() == before {
            return Err(MalformedTable);
        }
        todo = next;
    }
    Ok(known)
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum ScaleError {
    MissingRate,
    Number(Error),
}
impl From<Error> for ScaleError {
    fn from(error: Error) -> Self {
        Self::Number(error)
    }
}

pub struct Conversion<'a> {
    pub catalog: &'a Catalog,
    rates: &'a BTreeMap<String, Fraction>,
    circle: Option<Fraction>,
}

impl Catalog {
    pub fn conversion<'a>(&'a self, rates: &'a BTreeMap<String, Fraction>) -> Conversion<'a> {
        Conversion {
            catalog: self,
            rates,
            circle: None,
        }
    }
    pub fn turning(&self, expr: &[Factor]) -> Option<Turning> {
        let mut all = expr
            .iter()
            .filter_map(|(id, _)| self.unit(crate::single_id(id)?)?.traits.turning);
        let first = all.next()?;
        all.all(|t| t == first).then_some(first)
    }
}

impl Conversion<'_> {
    pub fn with_pi(mut self, circle: Fraction) -> Self {
        if circle > Fraction::zero() {
            self.circle = Some(circle);
        }
        self
    }

    fn scale(&self, scale: &Scale) -> Fraction {
        self.circle
            .as_ref()
            .map_or_else(|| scale.factor.clone(), |circle| scale.factor_with(circle))
    }

    /// The rate of the reference currency is always one. A missing or
    /// non-positive quote means there is no conversion for this expression.
    pub fn factor_of(&self, expr: &[Factor]) -> Option<Fraction> {
        let mut result: Option<Fraction> = None;
        for (id, exponent) in expr {
            let scale = &self.catalog.unit(crate::single_id(id)?)?.scale;
            let mut factor = self.scale(scale);
            if let Some((count, _)) = id.split_once(' ') {
                factor = factor.mul(decimal(count).ok()?);
            }
            if let Some(code) = &scale.currency
                && code != &self.catalog.base_currency
            {
                factor = factor.checked_div(self.rates.get(code)?)?;
            }
            if factor <= Fraction::zero() {
                return None;
            }
            let bits = factor.numer().bits().max(factor.denom().bits());
            if bits.saturating_mul(u64::from(exponent.unsigned_abs())) > 100_000 {
                return None;
            }
            let raised = match *exponent {
                1 => factor,
                -1 => factor.recip(),
                power => factor.pow(power),
            };
            let product = match result {
                Some(partial) => partial.mul(raised),
                None => raised,
            };
            if product.numer().bits().max(product.denom().bits()) > 100_000 {
                return None;
            }
            result = Some(product);
        }
        Some(result.unwrap_or_else(Fraction::one))
    }

    pub fn zero_of(&self, expr: &[Factor]) -> Fraction {
        if let [(id, 1)] = expr
            && let Some(unit) = self.catalog.unit(id)
            && !unit.scale.shift.is_zero()
        {
            return unit.scale.shift.clone().mul(self.scale(&unit.scale));
        }
        Fraction::zero()
    }
    pub fn power_of_turn(&self, from: &[Factor], to: &[Factor]) -> i32 {
        let (Some(source), Some(target)) = (self.catalog.turning(from), self.catalog.turning(to))
        else {
            return 0;
        };
        if source == target {
            return 0;
        }
        let turns = from
            .iter()
            .filter(|(id, _)| {
                crate::single_id(id)
                    .and_then(|one| self.catalog.unit(one))
                    .is_some_and(|u| u.traits.turning.is_some())
            })
            .fold(0i32, |n, (_, power)| n.saturating_add(*power));
        if source == Turning::Angle {
            turns.saturating_neg()
        } else {
            turns
        }
    }
    /// Preserve symbolic powers of π instead of inferring them from digits.
    pub fn size(&self, unit: &[Factor]) -> std::result::Result<Scalar, ScaleError> {
        let size = self.factor_of(unit).ok_or(ScaleError::MissingRate)?;
        let mut power = 0i32;
        for (name, n) in unit {
            let scale = &crate::single_id(name)
                .and_then(|id| self.catalog.unit(id))
                .ok_or(Error::OutOfDomain)?
                .scale;
            power = scale
                .power_of_pi
                .checked_mul(*n)
                .and_then(|p| power.checked_add(p))
                .filter(|p| p.unsigned_abs() <= 128)
                .ok_or(Error::TooLarge)?;
        }
        if power == 0 {
            return Ok(size.into());
        }
        let coefficient = size
            .checked_div(&pi().pow(power))
            .ok_or(Error::OutOfDomain)?;
        Ok(Scalar::scaled(coefficient, power)?)
    }
    /// A value counted by the convention of another unit for turns.
    pub fn turned(
        &self,
        value: &Scalar,
        from: &[Factor],
        to: &[Factor],
    ) -> std::result::Result<Scalar, Error> {
        let n = self.power_of_turn(from, to);
        if n == 0 {
            return Ok(value.clone());
        }
        if n.unsigned_abs() > 128 {
            return Err(Error::TooLarge);
        }
        value.mul(&Scalar::scaled(integer(2).pow(n), n)?)
    }
    /// The digits in a unit, assuming the value already has its dimension
    /// and its convention for counting turns.
    pub fn number_of(
        &self,
        value: &Scalar,
        unit: &[Factor],
    ) -> std::result::Result<Scalar, ScaleError> {
        let step = value.sub(&self.zero_of(unit).into())?;
        Ok(step.div(&self.size(unit)?)?)
    }
    /// A conversion beyond the exponent limit cannot supply a display row.
    pub fn turn_factor(&self, from: &[Factor], to: &[Factor]) -> Option<Fraction> {
        let power = self.power_of_turn(from, to);
        if power.unsigned_abs() > 512 {
            return None;
        }
        if power == 0 {
            return Some(Fraction::one());
        }
        let circle = self.circle.as_ref().unwrap_or(&self.catalog.circle);
        Some(circle.mul(integer(2)).pow(power))
    }
}
