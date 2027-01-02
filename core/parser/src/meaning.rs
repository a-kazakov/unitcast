//! Canonical forms for checking that the printed line is still the same expression.
use crate::*;
use std::{collections::BTreeMap, ops::Neg};
use unitcast_number::{BigInt, One, Zero};

#[derive(Default)]
struct Folds {
    failed: std::collections::BTreeSet<*const Node>,
    #[cfg(test)]
    visits: usize,
}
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
    Angle(String, bool),
    Day,
    Zone(String),
    Now(jiff::Timestamp),
    Interval(IntervalKind),
    Date(jiff::civil::Date),
    Moment(jiff::civil::DateTime, String),
    Time(jiff::civil::Time),
    SourceZone(String),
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
impl Target {
    /// The name of a format and the order of the units in a list only affect spelling.
    fn same_form(&self, other: &Self) -> bool {
        let sorted = |list: &[Vec<UnitFactor>]| {
            let mut all: Vec<_> = list.iter().map(|u| powers(u)).collect();
            all.sort();
            all
        };
        match (self, other) {
            (Self::Unit(a), Self::Unit(b)) => powers(a) == powers(b),
            (Self::Units(a), Self::Units(b)) => sorted(a) == sorted(b),
            (Self::Rational(_), Self::Rational(_)) | (Self::Roman(_), Self::Roman(_)) => true,
            _ => self == other,
        }
    }
}
impl Tree {
    pub fn same_meaning(&self, other: &Self) -> bool {
        let same_form = match (&self.target, &other.target) {
            (Some(a), Some(b)) => a.same_form(b),
            (a, b) => a.is_none() && b.is_none(),
        };
        same_form && self.value.same_meaning(&other.value)
    }
}
impl Node {
    pub fn same_meaning(&self, other: &Self) -> bool {
        self.meaning(&mut Folds::default()) == other.meaning(&mut Folds::default())
    }
    // Canonicalization descends through every sum and product that cannot
    // fold to a number. Remember failed prefixes so the next level does
    // not walk to the first non-numeric operand again.
    fn number_in(&self, folds: &mut Folds) -> Option<Fraction> {
        let key = std::ptr::from_ref(self);
        if folds.failed.contains(&key) {
            return None;
        }
        #[cfg(test)]
        {
            folds.visits = folds.visits.saturating_add(1);
        }
        let result = self.fold_with(|child| child.number_in(folds));
        if result.is_none() {
            folds.failed.insert(key);
        }
        result
    }

    fn measured(&self, folds: &mut Folds) -> Option<Meaning> {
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
                return Some(Meaning::Amount(Box::new(child.meaning(folds)), units));
            }
            node = child;
        }
    }
    fn meaning(&self, folds: &mut Folds) -> Meaning {
        if let Some(n) = self.number_in(folds) {
            return Meaning::Number(n);
        }
        let head = match &self.kind {
            Expr::Number(n, _) => return Meaning::Number(n.clone()),
            Expr::Constant(id) => Head::Constant(*id),
            Expr::Timestamp(_) => Head::Timestamp,
            Expr::Factorial(_, step) => Head::Factorial(*step),
            Expr::Percent(_) => Head::Percent,
            Expr::Call(fun, _, _) => Head::Call(*fun),
            Expr::AtZone(_, zone) => Head::Zone(zone.id.clone()),
            Expr::Interval(_, _, t) => Head::Interval(*t),
            Expr::Now(t) => Head::Now(*t),
            Expr::Date(date) => Head::Date(*date),
            Expr::Moment(date, zone) => Head::Moment(*date, zone.id.clone()),
            Expr::Time(time) => Head::Time(*time),
            Expr::SourceZone(_, z) => Head::SourceZone(z.id.clone()),
            Expr::Angle(_, unit, numeric) => Head::Angle(unit.id.clone(), *numeric),
            Expr::Day(_) => Head::Day,
            Expr::Binary(
                operator @ (Operator::Add | Operator::Subtract | Operator::Power),
                _,
                _,
            ) => Head::Operator(*operator),
            Expr::Quantity(..) | Expr::PerUnit(..) | Expr::Negate(_) | Expr::Binary(..) => {
                if let Some(amount) = self.measured(folds) {
                    return amount;
                }
                let mut value = Fraction::one();
                let mut parts = Vec::new();
                self.collect_product(false, &mut value, &mut parts, folds);
                return Meaning::Product(value, parts);
            }
        };
        Meaning::Compound(
            head,
            self.parts()
                .into_iter()
                .map(|part| part.meaning(folds))
                .collect(),
        )
    }

    fn collect_product(
        &self,
        inverse: bool,
        value: &mut Fraction,
        parts: &mut Vec<(bool, Meaning)>,
        folds: &mut Folds,
    ) {
        if let Some(n) = self.number_in(folds).filter(|n| !inverse || !n.is_zero()) {
            let result = if inverse {
                unitcast_number::quotient(value, &n)
            } else {
                Some(unitcast_number::product(value, &n))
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
                a.collect_product(inverse, value, parts, folds);
                b.collect_product(
                    inverse != (*operator == Operator::Divide),
                    value,
                    parts,
                    folds,
                );
            }
            Expr::Negate(a) => {
                *value = (&*value).neg();
                a.collect_product(inverse, value, parts, folds);
            }
            Expr::PerUnit(n, u) | Expr::Quantity(n, u) => {
                if let Some(amount) = self.measured(folds) {
                    parts.push((inverse, amount));
                    return;
                }
                n.collect_product(inverse, value, parts, folds);
                let mut units = powers(u);
                for power in units.values_mut() {
                    *power = power.saturating_neg()
                }
                parts.push((
                    !inverse,
                    Meaning::Amount(Box::new(Meaning::Number(Fraction::one())), units),
                ));
            }
            _ => parts.push((inverse, self.meaning(folds))),
        }
    }
}

#[test]
fn comparing_a_chain_visits_each_prefix_once() {
    let span = Span::default();
    let term = || Box::new(Node::new(Expr::Constant(Constant::Pi), span));
    for operator in [Operator::Add, Operator::Multiply, Operator::Divide] {
        for length in [12usize, 24, 48, 96] {
            let mut tree = term();
            for _ in 1..length {
                tree = Box::new(Node::new(Expr::Binary(operator, tree, term()), span));
            }
            let mut folds = Folds::default();
            tree.meaning(&mut folds);
            assert_eq!(folds.visits, length.saturating_mul(2).saturating_sub(1));
        }
    }
}
