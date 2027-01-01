//! Canonical forms for checking that the printed line is still the same expression.
use crate::*;
use std::{
    collections::BTreeMap,
    ops::{Mul, Neg},
};
use unitcast_number::{BigInt, CheckedDiv, One, Zero};

type Powers = BTreeMap<(String, BigInt), i32>;
#[derive(PartialEq)]
enum Meaning {
    Number(Fraction),
    Product(Fraction, Vec<(bool, Self)>),
    Amount(Box<Self>, Powers),
    Compound(Head, Vec<Self>),
}
#[derive(PartialEq)]
enum Head {
    Constant(Constant),
    Factorial(u32),
    Percent,
    Timestamp,
    Call(Function),
    Operator(Operator),
    Conversion(Vec<Powers>, bool),
    Zone(String),
    Base(u32),
    TargetPercent,
    TargetRational,
    TargetRoman,
    TargetTimestamp,
    TargetDay(Option<String>),
    Date(jiff::civil::Date),
    Moment(jiff::civil::DateTime, String),
    Time(jiff::civil::Time, Option<String>),
}
fn powers(list: &[UnitFactor]) -> Powers {
    let mut keys = Powers::new();
    for factor in list {
        let sum = keys
            .entry((factor.id.clone(), factor.count.clone()))
            .or_default();
        *sum = sum.saturating_add(factor.exponent);
    }
    keys.retain(|_, value| *value != 0);
    keys
}
impl Node {
    pub fn same_meaning(&self, other: &Self) -> bool {
        self.meaning() == other.meaning()
    }
    fn measured(&self) -> Option<Meaning> {
        let mut node = self;
        let mut units = Powers::new();
        loop {
            let (child, list) = match &node.kind {
                Expr::PerUnit(n, u) => (n, u),
                Expr::Quantity(n, u) if u.iter().any(|f| f.exponent > 0) => (n, u),
                _ => return None,
            };
            for (key, n) in powers(list) {
                let power = units.entry(key).or_default();
                *power = power.saturating_add(n);
            }
            if matches!(node.kind, Expr::Quantity(..)) {
                units.retain(|_, n| *n != 0);
                return Some(Meaning::Amount(Box::new(child.meaning()), units));
            }
            node = child;
        }
    }
    fn meaning(&self) -> Meaning {
        if let Some(n) = self.folded() {
            return Meaning::Number(n);
        }
        let head = match &self.kind {
            Expr::Number(n, _) => return Meaning::Number(n.clone()),
            Expr::Constant(id) => Head::Constant(*id),
            Expr::Timestamp(_) => Head::Timestamp,
            Expr::Factorial(_, step) => Head::Factorial(*step),
            Expr::Percent(_) => Head::Percent,
            Expr::Call(fun, _, _) => Head::Call(*fun),
            Expr::Date(date) => Head::Date(*date),
            Expr::Moment(date, zone) => Head::Moment(*date, zone.id.clone()),
            Expr::Time(time, zone) => Head::Time(*time, zone.as_ref().map(|z| z.id.clone())),
            Expr::Convert(_, target, numeric) => match target {
                Target::Unit(u) => Head::Conversion(vec![powers(u)], *numeric),
                Target::Units(list) => {
                    let mut all: Vec<_> = list.iter().map(|u| powers(u)).collect();
                    all.sort();
                    Head::Conversion(all, *numeric)
                }
                Target::Zone(z) => Head::Zone(z.id.clone()),
                Target::NumberBase(n) => Head::Base(*n),
                Target::Percent => Head::TargetPercent,
                Target::Rational(_) => Head::TargetRational,
                Target::Roman(_) => Head::TargetRoman,
                Target::Timestamp => Head::TargetTimestamp,
                Target::Day(z) => Head::TargetDay(z.as_ref().map(|z| z.id.clone())),
            },
            Expr::Binary(
                operator @ (Operator::Add | Operator::Subtract | Operator::Power),
                _,
                _,
            ) => Head::Operator(*operator),
            Expr::Quantity(..) | Expr::PerUnit(..) | Expr::Negate(_) | Expr::Binary(..) => {
                if let Some(amount) = self.measured() {
                    return amount;
                }
                let mut value = Fraction::one();
                let mut parts = Vec::new();
                self.collect_product(false, &mut value, &mut parts);
                return Meaning::Product(value, parts);
            }
        };
        Meaning::Compound(head, self.parts().into_iter().map(Node::meaning).collect())
    }

    fn collect_product(
        &self,
        inverse: bool,
        value: &mut Fraction,
        parts: &mut Vec<(bool, Meaning)>,
    ) {
        if let Some(n) = self.folded().filter(|n| !inverse || !n.is_zero()) {
            let result = if inverse {
                value.checked_div(&n)
            } else {
                Some((&*value).mul(&n))
            };
            if let Some(result) =
                result.filter(|v| v.numer().bits() <= 32768 && v.denom().bits() <= 32768)
            {
                *value = result
            } else {
                parts.push((inverse, Meaning::Number(n)))
            }
            return;
        }
        match &self.kind {
            Expr::Binary(operator @ (Operator::Multiply | Operator::Divide), a, b) => {
                a.collect_product(inverse, value, parts);
                b.collect_product(inverse != (*operator == Operator::Divide), value, parts);
            }
            Expr::Negate(a) => {
                *value = (&*value).neg();
                a.collect_product(inverse, value, parts);
            }
            Expr::PerUnit(n, u) | Expr::Quantity(n, u) => {
                if let Some(amount) = self.measured() {
                    parts.push((inverse, amount));
                    return;
                }
                n.collect_product(inverse, value, parts);
                let mut units = powers(u);
                for power in units.values_mut() {
                    *power = power.saturating_neg()
                }
                parts.push((
                    !inverse,
                    Meaning::Amount(Box::new(Meaning::Number(Fraction::one())), units),
                ));
            }
            _ => parts.push((inverse, self.meaning())),
        }
    }
}
