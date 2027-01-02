//! Normalize marked reductions to a positive part of the base.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;
use std::ops::{Mul, Sub};
use unitcast_number::integer;
impl Reader<'_> {
    pub fn percentage(&mut self, mut value: Value) -> Result<Value> {
        if !value.plain() {
            return Ok(value);
        }
        let start = value.span();
        if self.has(|p| matches!(p, RemainingTenths)) {
            let n = value.node.folded().ok_or_else(|| incompatible(start))?;
            let left = if n < integer(10) {
                n.mul(integer(10))
            } else {
                n
            };
            self.step();
            value = Value::number(integer(100).sub(left), start);
            value.discount = Some(self.previous());
            value.shape.kind = Kind::Percent;
            return value.wrap(Expr::Percent, self.from(start));
        }
        if self.has(|p| matches!(p, LeadingPercentage))
            && self
                .get(1)
                .is_some_and(|w| w.token.value().is_some() && !w.space)
        {
            return Ok(value);
        }
        let reversed = self.has(|p| matches!(p, IncreaseMark));
        if reversed || self.has(|r| matches!(r, Percentage)) {
            self.step();
            value.reversed = reversed;
            value.shape.kind = Kind::Percent;
            value = value.wrap(Expr::Percent, self.from(start))?;
        }
        if self.has(|r| matches!(r, DecreaseSuffix)) && value.kind() == Kind::Percent {
            self.step();
            value.discount = Some(self.previous());
        }
        Ok(value)
    }
    pub fn remaining_percent(&self, mut value: Value) -> Result<Value> {
        let span = value.span();
        if let Expr::Percent(amount) = value.node.kind {
            let hundred = Box::new(Node::number(integer(100), value.discount.unwrap_or(span)));
            let n = Node::new(Expr::Binary(Operator::Subtract, hundred, amount), span);
            value.node.kind = Expr::Percent(Box::new(n));
            value.discount = None;
            return Ok(value);
        }
        Err(incompatible(span))
    }
    pub fn leading_discount(&mut self) -> Result<Value> {
        let span = self.span();
        self.step();
        let mut value = self.expression(JOIN)?;
        if !value.part() {
            return Err(incompatible(span.union(value.span())));
        }
        value.discount = Some(span);
        Ok(value)
    }
    pub fn reduction(&mut self, base: Value, mut part: Value) -> Result<Value> {
        part.discount = None;
        if part.kind() == Kind::Percent
            && let Expr::Negate(amount) = part.node.kind
        {
            part.node = amount;
        }
        self.adjust(Operator::Subtract, base, part)
    }

    // A percent sign on the base scopes over the adjusted numeral.
    pub fn adjust(&mut self, sign: Operator, mut base: Value, part: Value) -> Result<Value> {
        let span = base.span().union(part.span());
        let percent = matches!(base.node.kind, Expr::Percent(_));
        if let Expr::Percent(n) = base.node.kind {
            base.node = n;
            base.shape.kind = Kind::Number;
        }
        let change = self.binary(Operator::Multiply, part, base.clone())?;
        let mut result = self.binary(sign, base, change)?;
        if percent {
            result.shape.kind = Kind::Percent;
            result = result.wrap(Expr::Percent, span)?;
        }
        Ok(result)
    }
}
