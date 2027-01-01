//! Determine how the expression suggests displaying its result. There are
//! no conversion preferences here. The converter ranks candidates separately.
use super::*;
use std::ops::{Mul, Neg};
use unitcast_catalog::Turning;
use unitcast_number::{CheckedDiv, ToPrimitive};

fn literal(node: &Node) -> Option<Fraction> {
    match &node.kind {
        Expr::Number(n, _) => Some(n.clone()),
        Expr::Negate(x) if matches!(x.kind, Expr::Number(..)) => literal(x).map(Neg::neg),
        _ => None,
    }
}

fn part(node: &Node) -> Option<AmountPart> {
    let Expr::Quantity(n, unit) = &node.kind else {
        return None;
    };
    let [factor] = unit.as_slice() else {
        return None;
    };
    if factor.exponent != 1 || !factor.count.is_one() {
        return None;
    }
    Some(AmountPart {
        number: literal(n)?,
        unit: factor.id.clone(),
    })
}

fn follows(catalog: &Catalog, a: &AmountPart, b: &AmountPart) -> Option<bool> {
    let large = catalog.unit(&a.unit)?;
    let small = catalog.unit(&b.unit)?;
    Some(
        large.dimension == small.dimension
            && large.size_rank > small.size_rank
            && large.scale.currency == small.scale.currency
            && large
                .scale
                .factor
                .checked_div(&small.scale.factor)?
                .is_integer(),
    )
}

pub(super) fn written(catalog: &Catalog, mut tree: &Node) -> (bool, Vec<AmountPart>) {
    if let Expr::Convert(n, _, _) = &tree.kind {
        tree = n
    }
    while let Expr::Negate(n) = &tree.kind {
        tree = n
    }
    if let Expr::Quantity(n, _) = &tree.kind {
        return (literal(n).is_some(), vec![]);
    }
    let mut parts = vec![];
    while let Expr::Binary(Operator::Add, left, right) = &tree.kind {
        let Some(next) = part(right) else {
            return (false, vec![]);
        };
        parts.push(next);
        tree = left;
    }
    if !parts.is_empty()
        && let Some(first) = part(tree)
    {
        parts.push(first);
        parts.reverse();
        if parts
            .windows(2)
            .all(|pair| matches!(pair,[a,b] if follows(catalog,a,b)==Some(true)))
        {
            return (true, parts);
        }
    }
    (false, vec![])
}

pub(super) fn raised(unit: &[UnitFactor], power: &Fraction) -> Option<Target> {
    if unit.is_empty() {
        return None;
    }
    let mut result = unit.to_owned();
    for factor in &mut result {
        let exponent = power.mul(unitcast_number::BigInt::from(factor.exponent));
        if !exponent.is_integer() {
            return None;
        }
        factor.exponent = exponent
            .numer()
            .to_i32()
            .filter(|n| *n != 0 && n.unsigned_abs() <= 99)?;
    }
    Some(Target::Unit(result))
}

fn merge(
    input: Vec<UnitFactor>,
    same: impl Fn(&UnitFactor, &UnitFactor) -> bool,
) -> Option<Vec<UnitFactor>> {
    let mut result = Vec::new();
    for item in input {
        if let Some(i) = result.iter().position(|old| same(old, &item)) {
            let old = result.get_mut(i)?;
            old.exponent = old.exponent.checked_add(item.exponent)?;
            if old.exponent == 0 {
                result.remove(i);
            }
        } else {
            result.push(item)
        }
    }
    Some(result)
}

pub(super) fn product(
    catalog: &Catalog,
    left: &Measure,
    right: &Measure,
    divide: bool,
    dimension: &Dimension,
) -> Option<Target> {
    let a = unit(&left.source);
    let b = unit(&right.source);
    if a.is_empty() && !left.dimension.is_none() || b.is_empty() && !right.dimension.is_none() {
        return None;
    }
    if b.is_empty() {
        return (!a.is_empty()).then(|| Target::Unit(a.to_owned()));
    }
    if a.is_empty() && !divide {
        return Some(Target::Unit(b.to_owned()));
    }
    let mut all = a.to_owned();
    for factor in b {
        let mut factor = factor.clone();
        if divide {
            factor.exponent = factor.exponent.checked_neg()?;
        }
        all.push(factor)
    }
    // Cancel identical units before collecting dimensions, so that a ratio
    // between two standards retains the uncancelled one.
    let same = merge(all, |x, y| x.id == y.id && x.count == y.count)?;
    let merged = merge(same, |x, y| {
        if let (Some(x), Some(y)) = (catalog.unit(&x.id), catalog.unit(&y.id)) {
            if x.dimension.is_none() {
                x.traits.turning == Some(Turning::Angle) && y.traits.turning == Some(Turning::Angle)
            } else {
                x.dimension == y.dimension
            }
        } else {
            false
        }
    })?;
    let mut singles = merged.iter().filter(|f| {
        catalog.unit(&f.id).is_some_and(|u| {
            !u.dimension.is_none()
                && u.dimension.power(&integer(i64::from(f.exponent))) == *dimension
        })
    });
    if let Some(one) = singles.next()
        && singles.next().is_none()
    {
        let single = catalog.unit(&one.id)?;
        let rate = one.exponent < 0 || single.dimension == catalog.unit(&catalog.clock)?.dimension;
        let counts = rate
            && single.traits.turning.is_none()
            && merged.iter().any(|f| {
                catalog
                    .unit(&f.id)
                    .is_some_and(|u| u.traits.turning.is_some())
            });
        if !counts {
            return Some(Target::Unit(vec![one.clone()]));
        }
    }
    if catalog.dimension(&factors(&merged))? != *dimension {
        return None;
    }
    if dimension.is_none()
        && !merged
            .iter()
            .any(|f| catalog.unit(&f.id).is_some_and(|u| u.dimension.is_none()))
    {
        return None;
    }
    Some(Target::Unit(merged))
}
