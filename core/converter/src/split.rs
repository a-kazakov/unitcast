use crate::{Expression, Part, Row};
use std::ops::{Add, Mul, Sub};
use unitcast_catalog::{Conversion, key};
use unitcast_number::{CheckedDiv, Fraction, Signed, Zero, finite_decimal, integer};

fn divide(value: &Fraction, sizes: &[(Expression, Fraction)]) -> Option<Vec<Part>> {
    let mut rest = value.clone();
    let (last, others) = sizes.split_last()?;
    let mut parts = Vec::with_capacity(sizes.len());
    for (unit, size) in others {
        let whole = rest.checked_div(size)?.trunc();
        rest = rest.sub(whole.clone().mul(size));
        parts.push(Part {
            unit: unit.clone(),
            value: whole,
        });
    }
    parts.push(Part {
        unit: last.0.clone(),
        value: rest.checked_div(&last.1)?,
    });
    Some(parts)
}

fn round_part(value: &Fraction) -> Option<Fraction> {
    if finite_decimal(value).is_some_and(|s| s.replace('.', "").trim_matches('0').len() <= 6) {
        return Some(value.clone());
    }
    value.mul(integer(100)).round().checked_div(&integer(100))
}

/// Decompose in descending order. Rounding the last part can carry all
/// the way to the first, even when an intervening part would be absent.
/// `shown` is the value of a number in this unit as it is written.
pub fn split(
    conversion: &Conversion<'_>,
    value: &Fraction,
    units: &[Expression],
    shown: impl Fn(&Expression, &Fraction) -> Fraction,
) -> Option<Row> {
    let reference = units.first()?;
    let mut sizes = units
        .iter()
        .map(|unit| {
            let factor = conversion
                .factor_of(unit)?
                .checked_div(&conversion.turn_factor(reference, unit)?)?;
            Some((unit.clone(), factor))
        })
        .collect::<Option<Vec<_>>>()?;
    sizes.sort_by(|a, b| b.1.cmp(&a.1));
    let magnitude = value.abs();
    let mut parts = divide(&magnitude, &sizes)?;
    let unrounded = parts.clone();
    let mut rounded = false;
    if let Some(((unit, small), larger)) = sizes.split_last()
        && let Some((_, previous)) = larger.last()
    {
        let (last, whole) = parts.split_last_mut()?;
        let rest = shown(unit, &round_part(&last.value)?);
        if (&rest).mul(small) >= *previous {
            let carried = magnitude.sub(last.value.clone().mul(small)).add(previous);
            rounded = true;
            parts = divide(&carried, &sizes)?;
        } else if whole.iter().any(|p| !p.value.is_zero()) {
            rounded = rest != last.value;
            last.value = rest;
        }
    }
    let smallest = parts.last()?.clone();
    parts.retain(|p| !p.value.is_zero());
    if parts.is_empty() {
        parts.push(smallest);
    }
    Some(Row {
        key: sizes
            .iter()
            .map(|(u, _)| key(u))
            .collect::<Vec<_>>()
            .join("+"),
        parts,
        negative: value.is_negative(),
        rounded,
        unrounded,
    })
}
