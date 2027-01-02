//! Replace variable duration names by their chosen lengths for the printed
//! expression. Quantities which move a calendar retain their calendar units.
use super::*;
use std::ops::Mul;
use unitcast_number::{BigInt, CheckedDiv};

fn point(node: &Node) -> bool {
    match &node.kind {
        Expr::Now(_)
        | Expr::AtZone(..)
        | Expr::Date(_)
        | Expr::Moment(..)
        | Expr::Timestamp(_)
        | Expr::SourceZone(..)
        | Expr::Time(..) => true,
        Expr::Convert(child, ..) => point(child),
        Expr::Binary(op, a, b) => point(a) && (*op == Operator::Add || !point(b)),
        _ => false,
    }
}

/// Unit selections on a calendar have no alternative fixed lengths.
pub fn units_on_calendar(tree: &Node) -> Vec<&UnitFactor> {
    let mut work = vec![(tree, false)];
    let mut out = vec![];
    while let Some((node, on_calendar)) = work.pop() {
        if on_calendar && let Expr::Quantity(_, units) = &node.kind {
            out.extend(units)
        }
        if let Expr::Binary(_, a, b) = &node.kind {
            work.push((b, on_calendar || point(node)));
            work.push((a, on_calendar));
        } else {
            work.extend(
                node.parts()
                    .into_iter()
                    .rev()
                    .map(|child| (child, on_calendar)),
            )
        }
    }
    out
}

fn plain(node: &Node) -> bool {
    match &node.kind {
        Expr::Number(..) | Expr::Constant(_) | Expr::Percent(_) | Expr::Factorial(..) => true,
        Expr::Binary(..) | Expr::Negate(_) | Expr::Call(..) => node.parts().into_iter().all(plain),
        _ => false,
    }
}

fn binary(op: Operator, left: Node, right: Node, span: Span) -> Node {
    Node::new(Expr::Binary(op, Box::new(left), Box::new(right)), span)
}

fn magnitude(n: Fraction, span: Span) -> Node {
    let mut divisor = n.denom().clone();
    for prime in [BigInt::from(2), BigInt::from(5)] {
        use std::ops::{Div, Rem};
        while (&divisor).rem(&prime).is_zero() {
            divisor = divisor.div(&prime);
        }
    }
    let mut number = Node::number(n.mul(&divisor), span);
    if !divisor.is_one() {
        number = binary(
            Operator::Divide,
            number,
            Node::number(Fraction::from_integer(divisor), span),
            span,
        )
    }
    number
}

fn quantity(n: Fraction, unit: &str, span: Span, divisor: Option<i32>) -> Node {
    // A calendar length can be named by an unreduced quotient. Retain
    // its written form along with the exact value, including finite ones.
    let written = divisor.filter(|&d| d > 1).and_then(|d| {
        let numerator = (&n).mul(integer(i64::from(d)));
        unitcast_number::finite_decimal(&numerator).map(|digits| format!("{digits}/{d}"))
    });
    let number = if written.is_some() {
        Node::new(Expr::Number(n, written), span)
    } else {
        magnitude(n, span)
    };
    let mut factor = UnitFactor::new(unit, 1, span);
    factor.stated = divisor.is_some();
    Node::new(Expr::Quantity(Box::new(number), vec![factor]), span)
}

impl Evaluator<'_> {
    fn on_calendar(&self, tree: &Node) -> Option<Node> {
        let duration = self.value(tree).ok()?.amount().ok()?.calendar?;
        if duration.months.is_integer() {
            return Some(tree.clone());
        }
        let (months, days) = self.split_months(&duration).ok()?;
        let hours = duration
            .seconds
            .checked_div(&self.catalog.unit(&self.catalog.clock)?.scale.factor)?;
        let span = tree.span;
        let sum = [
            (months, &self.catalog.month),
            (days, &self.catalog.day),
            (hours, &self.catalog.clock),
        ]
        .into_iter()
        .filter(|(n, _)| !n.is_zero())
        .map(|(n, id)| quantity(n, id, span, None))
        .reduce(|a, b| binary(Operator::Add, a, b, span));
        sum.or_else(|| Some(quantity(integer(0), &self.catalog.day, span, None)))
    }

    fn mark(&self, factors: &mut [UnitFactor]) {
        for u in factors {
            u.stated = self
                .catalog
                .unit(&u.id)
                .is_some_and(|unit| unit.length.is_some());
        }
    }

    fn stated_quantity(&self, magnitude: Node, units: &[UnitFactor], span: Span) -> Node {
        let mut positive = vec![];
        let mut denominators = vec![];
        let mut lengths = vec![];
        for u in units {
            if u.exponent < 0 {
                denominators.push(u.clone());
            } else if let Some(length) = self.catalog.unit(&u.id).and_then(|v| v.length.as_ref()) {
                let count = Fraction::from_integer(u.count.clone());
                let term = quantity(
                    (&length.days).mul(count),
                    &self.catalog.day,
                    u.span,
                    Some(length.divisor),
                );
                lengths.push(if u.exponent == 1 {
                    term
                } else {
                    let power = Node::number(integer(i64::from(u.exponent)), u.span);
                    binary(Operator::Power, term, power, u.span)
                });
            } else {
                positive.push(u.clone());
            }
        }
        self.mark(&mut denominators);
        if lengths.is_empty() {
            positive.extend(denominators);
            return Node::new(Expr::Quantity(Box::new(magnitude), positive), span);
        }
        let initial = if !positive.is_empty() {
            Some(Node::new(
                Expr::Quantity(Box::new(magnitude), positive),
                span,
            ))
        } else {
            (!magnitude.folded().is_some_and(|v| v.is_one())).then_some(magnitude)
        };
        let result = initial
            .into_iter()
            .chain(lengths)
            .reduce(|a, b| binary(Operator::Multiply, a, b, span))
            .unwrap_or_else(|| Node::number(integer(1), span));
        if denominators.is_empty() {
            result
        } else {
            Node::new(Expr::PerUnit(Box::new(result), denominators), span)
        }
    }

    fn as_divisor(&self, child: &Node) -> Option<UnitFactor> {
        let Expr::Quantity(number, units) = &child.kind else {
            return None;
        };
        let first = units.first()?;
        if first.exponent != 1 || first.id != self.catalog.day {
            return None;
        }
        let days = number.folded()?;
        let named = self
            .catalog
            .units
            .iter()
            .find(|u| u.length.as_ref().is_some_and(|length| length.days == days))?;
        let source = if first.span == Span::default() {
            child.span
        } else {
            first.span
        };
        let mut unit = UnitFactor::new(&named.id, -1, source);
        unit.stated = true;
        Some(unit)
    }

    pub fn with_lengths(&self, tree: &Node) -> Node {
        // Rebuild from the leaves so long left-associated expressions
        // do not need a call frame per operation on the platform stack.
        let mut work = vec![(tree, false)];
        let mut ready = Vec::new();
        while let Some((node, visited)) = work.pop() {
            if visited {
                let Some(shown) = self.stated_node(node, &mut ready) else {
                    return tree.clone();
                };
                ready.push(shown);
            } else {
                work.push((node, true));
                work.extend(node.parts().into_iter().rev().map(|part| (part, false)));
            }
        }
        ready.pop().unwrap_or_else(|| tree.clone())
    }

    fn stated_node(&self, tree: &Node, ready: &mut Vec<Node>) -> Option<Node> {
        let span = tree.span;
        let expr = match &tree.kind {
            Expr::Quantity(_, u) => return Some(self.stated_quantity(ready.pop()?, u, span)),
            Expr::PerUnit(_, u) => {
                let mut u = u.clone();
                self.mark(&mut u);
                Expr::PerUnit(Box::new(ready.pop()?), u)
            }
            Expr::Convert(_, t, numeric) => {
                let mut target = t.clone();
                match &mut target {
                    Target::Unit(units) => self.mark(units),
                    Target::Units(all) => {
                        for units in all {
                            self.mark(units)
                        }
                    }
                    _ => {}
                }
                Expr::Convert(Box::new(ready.pop()?), target, *numeric)
            }
            Expr::Binary(op, _, b) => {
                let right = ready.pop()?;
                let mut left = ready.pop()?;
                let mut right = if point(tree) {
                    self.on_calendar(b).unwrap_or(right)
                } else {
                    right
                };
                if *op == Operator::Divide
                    && let Some(divisor) = self.as_divisor(&right)
                    && let Expr::Quantity(magnitude, unit) = &mut right.kind
                {
                    if unit.len() == 1 {
                        // A stated numerator already contains a number.
                        // Keep it whole under the following division.
                        if let Expr::Quantity(_, u) | Expr::PerUnit(_, u) = &mut left.kind
                            && !u.iter().any(|f| f.exponent > 0 && f.stated)
                        {
                            u.push(divisor);
                            left.span = span;
                            return Some(left);
                        }
                        return Some(Node::new(
                            if plain(&left) {
                                Expr::Quantity(Box::new(left), vec![divisor])
                            } else {
                                Expr::PerUnit(Box::new(left), vec![divisor])
                            },
                            span,
                        ));
                    }
                    // A stated length over further divisors is grouped on
                    // the printed line. Preserve that grouping when typed.
                    if let Some((first, below)) = unit.split_first()
                        && below.iter().all(|u| u.exponent < 0)
                    {
                        let length = Node::new(
                            Expr::Quantity(magnitude.clone(), vec![first.clone()]),
                            right.span,
                        );
                        right.kind = Expr::PerUnit(Box::new(length), below.to_vec());
                    } else if !matches!(&magnitude.kind, Expr::Binary(Operator::Multiply, one, _) if one.folded().is_some_and(|n| n.is_one()))
                    {
                        let pos = magnitude.span;
                        **magnitude = binary(
                            Operator::Multiply,
                            Node::number(integer(1), pos),
                            *magnitude.clone(),
                            pos,
                        );
                    }
                }
                return Some(binary(*op, left, right, span));
            }
            Expr::Percent(_) => Expr::Percent(Box::new(ready.pop()?)),
            Expr::Negate(_) => Expr::Negate(Box::new(ready.pop()?)),
            Expr::Factorial(_, k) => Expr::Factorial(Box::new(ready.pop()?), *k),
            Expr::Interval(_, _, reference) => {
                let start = ready.pop()?;
                Expr::Interval(Box::new(ready.pop()?), Box::new(start), *reference)
            }
            Expr::SourceZone(_, zone) => Expr::SourceZone(Box::new(ready.pop()?), zone.clone()),
            Expr::AtZone(_, zone) => Expr::AtZone(Box::new(ready.pop()?), zone.clone()),
            Expr::Timestamp(_) => Expr::Timestamp(Box::new(ready.pop()?)),
            Expr::Call(f, args, angle) => Expr::Call(
                *f,
                ready.split_off(ready.len().checked_sub(args.len())?),
                angle.clone(),
            ),
            _ => return Some(tree.clone()),
        };
        Some(Node::new(expr, span))
    }
}
