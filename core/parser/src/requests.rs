//! Questions with an introductory word or a calendar period. Restrict
//! both forms to the phrase they govern, including any parentheses.
use crate::{algebra::*, grammar::Reader, lexicon::Sense, search::Result, *};
use Production::*;
use jiff::civil::Date;
use unitcast_number::Signed;

// Only inspect short numeric literals when deciding whether the old value
// needs an absolute value. Larger expressions can keep it until evaluation.
fn short_numbers(node: &Node) -> bool {
    match &node.kind {
        Expr::Number(n, _) => {
            if n.numer().bits() > 333 || n.denom().bits() > 333 {
                return false;
            }
            unitcast_number::finite_decimal(n).is_some_and(|text| {
                let scale = text.split_once('.').map_or(0, |(_, digits)| digits.len());
                let precision = text
                    .bytes()
                    .filter(u8::is_ascii_digit)
                    .skip_while(|b| *b == b'0')
                    .count()
                    .max(1);
                precision.saturating_add(scale) <= 100
            })
        }
        Expr::Negate(n) => short_numbers(n),
        Expr::Binary(_, l, r) => short_numbers(l) && short_numbers(r),
        _ => false,
    }
}

impl Reader<'_> {
    pub(super) fn at_start(&self) -> bool {
        self.at == 0
            || self
                .at
                .checked_sub(1)
                .and_then(|i| self.words.get(i))
                .is_some_and(|w| w.token.text == "(")
    }

    /// Find a separator without opening a nested group. A closing
    /// parenthesis ends the current phrase.
    fn separator(&self, test: fn(Production) -> bool) -> Option<usize> {
        let mut depth = 0usize;
        for (index, word) in self.words.iter().enumerate().skip(self.at) {
            match word.token.text.as_str() {
                "(" => depth = depth.saturating_add(1),
                ")" => depth = depth.checked_sub(1)?,
                _ if depth == 0 && word.alt.has(test) => return Some(index),
                _ => {}
            }
        }
        None
    }

    fn before_mark(&mut self, mark: usize) -> Result<Value> {
        if mark <= self.at || mark >= self.words.len() {
            return Err(self.failure(Reason::Syntax));
        }
        let rest = self.words.split_off(mark);
        let first = self.expression(SUM);
        self.words.extend(rest);
        if self.at != mark {
            return Err(self.failure(Reason::Syntax));
        }
        self.step();
        first
    }

    pub fn requested(&mut self) -> Result<Option<Value>> {
        let start = self.span();
        if self.has(|p| matches!(p, ChangePercent | AskShare)) {
            let change = self.has(|p| matches!(p, ChangePercent));
            let scope = if self.alternate_scope == Some(self.at) {
                UNARY
            } else {
                SUM
            };
            self.step();
            if change && self.has(|p| matches!(p, ChangeStart)) {
                self.step();
            }
            let mark = if change {
                self.separator(|p| matches!(p, ChangeMiddle))
            } else {
                self.separator(|p| matches!(p, ShareJoin))
            };
            let first = self.before_mark(mark.ok_or_else(|| error(Reason::Syntax, start))?)?;
            let second = self.expression(scope)?;
            let whole = self.from(start);
            let answer = if change {
                if first.weight.saturating_mul(2).saturating_add(second.weight) > 4096 {
                    return Err(error(Reason::TooComplex, whole));
                }
                self.binary(Operator::Subtract, second, first.clone())
                    .and_then(|delta| {
                        let number = match &first.node.kind {
                            Expr::Quantity(n, _) => n.as_ref(),
                            _ => first.node.as_ref(),
                        };
                        let divisor = if short_numbers(number)
                            && number.folded().is_some_and(|n| !n.is_negative())
                        {
                            first
                        } else {
                            let span = first.span();
                            self.call(Function::Absolute, vec![first], span, span)?
                        };
                        self.apply(Action::Share, delta, divisor)
                    })
            } else {
                self.apply(Action::Share, first, second)
            };
            return answer.map(Some).map_err(|mut e| {
                e.span = whole;
                e
            });
        }
        if self.has(|p| matches!(p, WholeFirst)) {
            self.step();
            let whole = self.expression(JOIN)?;
            let part = self.expression(SUM)?;
            return self.apply(Action::Share, part, whole).map(Some);
        }
        if self.at_start() && !self.is("(") {
            let ask = self.has(|r| matches!(r, AskRate));
            let offset = usize::from(ask);
            let join = self
                .get(offset)
                .is_some_and(|w| w.alt.has(|p| matches!(p, RateJoin)));
            let position = offset.saturating_add(usize::from(join));
            let suffix = self
                .get(position.saturating_add(1))
                .filter(|w| w.alt.has(|p| matches!(p, AskRate)));
            if ask || suffix.is_some() {
                self.at = self.at.saturating_add(position);
                let marked = self.unit().is_some_and(|unit|matches!(unit.reading.factors.as_slice(),[(id,1)] if self.parser.data.units.get(id).is_some_and(|u|u.standard.is_some())));
                if !marked {
                    return Err(error(
                        Reason::Syntax,
                        suffix.map_or(start, |w| w.token.span),
                    ));
                }
                let mut value = self.implied_one()?;
                let source = self.from(start);
                if let Expr::Quantity(count, _) = &mut value.node.kind {
                    count.span = source;
                }
                value.node.span = source;
                if !ask {
                    self.step();
                }
                return Ok(Some(value));
            }
        }
        if self.at_start()
            && self.default(|p| matches!(p, CalendarPeriod))
            && let Some((unit, first, last, end)) = self.period_question()
        {
            let factors = self.spelled(
                self.unit_after(unit)
                    .ok_or_else(|| self.failure(Reason::Syntax))?,
                self.get(unit).map_or(start, |w| w.token.span),
                1,
            );
            // A duration spelling before a year names the period.
            // The requested unit alone is a reading of a quantity.
            self.literal_units.extend(
                self.words
                    .iter()
                    .skip(self.at)
                    .take(end)
                    .enumerate()
                    .filter(|(i, w)| *i != unit && w.alt.unit.is_some())
                    .map(|(_, w)| w.token.span),
            );
            self.at = self.at.saturating_add(end);
            let all = self.from(start);
            let day = |date| Value::new(Expr::Date(date), all, Shape::of(Kind::Date));
            let elapsed = self.binary(Operator::Subtract, day(last), day(first))?;
            self.penalty = self.penalty.saturating_sub(crate::weights::PERIOD_LENGTH);
            // An explicit target following the period replaces the
            // question's unit. Parentheses complete the inner request.
            if self.has(|p| matches!(p, Target)) {
                return Ok(Some(elapsed));
            }
            return self
                .convert(elapsed, crate::Target::Unit(factors), all)
                .map(Some);
        }
        Ok(None)
    }

    fn duration_at(&self, n: usize) -> bool {
        self.unit_after(n)
            .zip(self.parser.data.units.get(&self.parser.data.clock))
            .is_some_and(|(u, clock)| {
                self.parser.shape(&self.spelled(u, Span::default(), 1)).dim == clock.dimension
            })
    }

    fn period_question(&self) -> Option<(usize, Date, Date, usize)> {
        let asks = |n| {
            self.get(n)
                .is_some_and(|w| w.alt.has(|p| matches!(p, CountQuestion)))
        };
        let join = |n| {
            self.get(n)
                .is_some_and(|w| w.alt.has(|p| matches!(p, PeriodJoin)))
        };
        let finished = |n| {
            self.get(n).is_none_or(|w| {
                w.token.text == ")"
                    || w.alt.has(|p| matches!(p, Target))
                        && self.unit_after(n.saturating_add(1)).is_some()
            })
        };
        let unit = usize::from(asks(0));
        if self.duration_at(unit) {
            let mark = unit.saturating_add(1);
            if (unit == 1 || join(mark))
                && let Some((first, last, end)) =
                    self.period_at(mark.saturating_add(usize::from(join(mark))))
                && finished(end)
            {
                return Some((unit, first, last, end));
            }
        }
        let (first, last, after) = self.period_at(usize::from(join(0)))?;
        let unit = after.saturating_add(usize::from(asks(after)));
        let end = unit.saturating_add(1);
        (finished(end)
            && (asks(after) || self.get(after)?.alt.has(|p| matches!(p, CountUnit)))
            && self.duration_at(unit))
        .then_some((unit, first, last, end))
    }

    fn period_at(&self, start: usize) -> Option<(Date, Date, usize)> {
        let year_at = |n: usize| {
            let token = self.get(n)?.token;
            if !token.text.bytes().all(|d| d.is_ascii_digit()) || token.text.len() != 4 {
                return None;
            }
            let year: i16 = self.whole_at(n)?.try_into().ok()?;
            let next = n.saturating_add(1);
            let era = self
                .get(next)
                .is_some_and(|w| w.alt.has(|p| matches!(p, YearMark)));
            let years = if era
                && self.get(next).is_some_and(|w| {
                    self.parser
                        .entries(&folded_key(&w.token.text))
                        .next()
                        .is_some()
                }) {
                1900..=2100
            } else {
                1000..=9999
            };
            years
                .contains(&year)
                .then_some((year, next.saturating_add(usize::from(era))))
        };
        let before = year_at(start).or_else(|| {
            if self.duration_at(start) {
                year_at(start.saturating_add(1))
            } else {
                None
            }
        });
        let index = before.map_or(start, |(_, n)| n);
        let month = self.get(index).and_then(|w| {
            w.alt.uses.iter().find_map(|s| match s {
                Sense::Month(m) => i8::try_from(*m).ok(),
                _ => None,
            })
        });
        if let Some(month) = month {
            let next = index.saturating_add(1);
            let after = next.saturating_add(usize::from(
                self.get(next)
                    .is_some_and(|w| w.alt.has(|p| matches!(p, ShareJoin))),
            ));
            let (year, end) = if let Some((year, _)) = before {
                (year, next)
            } else if let Some(pair) = year_at(after) {
                pair
            } else {
                let current = self.now_at(&self.home()).ok()?;
                (
                    current
                        .year()
                        .checked_add(i16::from(month < current.month()))?,
                    next,
                )
            };
            let first = Date::new(year, month, 1).ok()?;
            let last = if month == 12 {
                Date::new(year.checked_add(1)?, 1, 1)
            } else {
                Date::new(year, month.checked_add(1)?, 1)
            }
            .ok()?;
            Some((first, last, end))
        } else {
            let (year, end) = before?;
            Some((
                Date::new(year, 1, 1).ok()?,
                Date::new(year.checked_add(1)?, 1, 1).ok()?,
                end,
            ))
        }
    }

    /// Only an early part can take a whole sum as its
    /// second operand. Parenthesized values count as one regardless of
    /// their length. This keeps a repeated chain from nesting each sum.
    pub fn whole_level(&self) -> u8 {
        let mut remaining = 10usize;
        let mut depth = 0usize;
        for word in self.words.iter().take(self.at.saturating_sub(1)).rev() {
            match word.token.text.as_str() {
                ")" => depth = depth.saturating_add(1),
                "(" if depth == 0 => return SUM,
                "(" => depth = depth.saturating_sub(1),
                _ => {}
            }
            if depth == 0 {
                let Some(n) = remaining.checked_sub(1) else {
                    return PHRASE;
                };
                remaining = n;
            }
        }
        SUM
    }

    /// A conversion marker followed by the percentage sign or word
    /// and the marker of a whole asks for the share of that whole.
    pub fn share_conversion(&self) -> bool {
        self.has(|p| matches!(p, Production::Target))
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|p| matches!(p, Percentage)))
            && self
                .get(2)
                .is_some_and(|w| w.alt.has(|p| matches!(p, ShareJoin)))
    }

    /// A final percentage question asks for a ratio. Written fractions
    /// keep their ordinary multiplicative interpretation.
    pub fn share_end(&self, part: &Value) -> Option<(usize, Action)> {
        if part.kind() != Kind::Number {
            return None;
        }
        fn unsigned(mut node: &Node) -> &Node {
            while let Expr::Negate(child) = &node.kind {
                node = child;
            }
            node
        }
        let base = unsigned(&part.node);
        let fraction = matches!(&base.kind, Expr::Binary(Operator::Divide,l,r)
            if l.span == r.span && matches!(l.kind,Expr::Number(_,None)) && matches!(r.kind, Expr::Number(_,None)));
        if (fraction || matches!(base.kind, Expr::Number(_, None)))
            && base
                .folded()
                .is_some_and(|n| n < unitcast_number::integer(1))
        {
            return None;
        }
        let last = self.separator(|p| matches!(p, AskShare | Production::Target))?;
        let after = last.saturating_add(1);
        // Leave a written conversion for the enclosing expression. It
        // applies to the entire sum, including any earlier terms.
        let (end, resume) = if self.words.get(last)?.alt.has(|r| matches!(r, AskShare)) {
            (after, (last, Action::Share))
        } else if self.words.get(after)?.alt.has(|p| matches!(p, Percentage)) {
            (after.saturating_add(1), (last, Action::Divide))
        } else {
            return None;
        };
        self.words
            .get(end)
            .is_none_or(|w| w.token.text == ")")
            .then_some(resume)
    }
}
