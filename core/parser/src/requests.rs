//! Questions with an introductory word or a calendar period. Restrict
//! both forms to the phrase they govern, including any parentheses.
use crate::{algebra::*, grammar::Reader, search::Result, *};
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

    /// share := part / whole, shown as a percentage
    pub(super) fn share(&mut self, part: Value, whole: Value, span: Span) -> Result<Request> {
        let ratio = self.binary(Operator::Divide, part, whole)?;
        self.convert(ratio, crate::Target::Percent, span)
    }

    /// The second operand of a question about a share that follows its first one.
    pub(super) fn share_of(&mut self, first: &Value) -> Result<Option<(Action, Value)>> {
        if self.share_conversion() {
            self.at = self.at.saturating_add(3);
            return Ok(Some((Action::Divide, self.expression(SUM)?)));
        }
        let Some(w) = self.word() else {
            return Ok(None);
        };
        if let Some(row) = w.alt.relation(Position::Between)
            && row.level == QUERY
        {
            self.step();
            let start = self.at;
            let second = self.expression(row.right_level())?;
            let (_, action) = self.score_relation(w.alt, first, &second, true, start..self.at)?;
            return Ok(Some((action, second)));
        }
        let adjacent = relation(self.parser.defaults.iter().copied(), Position::Implicit);
        if let Some(adjacent) = adjacent.filter(|_| self.starts_value() && !first.grouped) {
            let start = self.at;
            if let Ok(second) = self.expression(adjacent.right_level())
                && self
                    .word()
                    .and_then(|w| w.alt.relation(Position::After))
                    .is_some_and(|row| row.level == QUERY)
            {
                self.step();
                return Ok(Some((Action::Divide, second)));
            }
            self.at = start;
        }
        Ok(None)
    }

    /// The questions that begin with their own word or name a calendar period.
    pub(super) fn requested(&mut self) -> Result<Option<Request>> {
        let start = self.span();
        if self.has(|p| matches!(p, ChangePercent | AskShare)) {
            let change = self.has(|p| matches!(p, ChangePercent));
            self.step();
            if change {
                self.skip_role(|p| matches!(p, ChangeStart));
            }
            let mark = if change {
                self.separator(|p| matches!(p, ChangeMiddle))
            } else {
                self.separator(|p| matches!(p, ShareJoin))
            };
            let first = self.before_mark(mark.ok_or_else(|| error(Reason::Syntax, start))?)?;
            let second = self.expression(SUM)?;
            let whole = self.from(start);
            let answer = if change {
                self.change(first, second, whole)
            } else {
                self.share(first, second, whole)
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
            return self.share(part, whole, self.from(start)).map(Some);
        }
        if self.default(|p| matches!(p, CalendarPeriod))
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
            // An explicit target replaces the unit of the question.
            return if self.has(|p| matches!(p, Target)) {
                self.conversion(elapsed)
            } else {
                self.convert(elapsed, crate::Target::Unit(factors), all)
            }
            .map(Some);
        }
        Ok(None)
    }

    fn change(&mut self, first: Value, second: Value, whole: Span) -> Result<Request> {
        if first.weight.saturating_mul(2).saturating_add(second.weight) > 4096 {
            return Err(error(Reason::TooComplex, whole));
        }
        let delta = self.binary(Operator::Subtract, second, first.clone())?;
        let number = match &first.node.kind {
            Expr::Quantity(n, _) => n.as_ref(),
            _ => first.node.as_ref(),
        };
        let divisor = if short_numbers(number) && number.folded().is_some_and(|n| !n.is_negative())
        {
            first
        } else {
            let span = first.span();
            self.call(Function::Absolute, vec![first], span, span)?
        };
        self.share(delta, divisor, whole)
    }

    /// The price of one unit of money that is named alone.
    pub fn asked_rate(&mut self) -> Result<Option<Value>> {
        if !self.at_start() || self.is("(") {
            return Ok(None);
        }
        let start = self.span();
        let ask = self.has(|r| matches!(r, AskRate));
        let offset = usize::from(ask);
        let join = self.has_at(offset, |p| matches!(p, RateJoin));
        let position = offset.saturating_add(usize::from(join));
        let suffix = self
            .get(position.saturating_add(1))
            .filter(|w| w.alt.has(|p| matches!(p, AskRate)));
        if !ask && suffix.is_none() {
            return Ok(None);
        }
        self.at = self.at.saturating_add(position);
        let priced = |id: &str| self.parser.data.units.get(id)?.standard.as_ref();
        let marked = self.unit().is_some_and(
            |unit| matches!(unit.reading.factors.as_slice(), [(id, 1)] if priced(id).is_some()),
        );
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
        Ok(Some(value))
    }

    fn duration_at(&self, n: usize) -> bool {
        self.unit_after(n).is_some_and(|u| {
            let units = self.spelled(u, Span::default(), 1);
            self.duration_dimension() == Some(&self.parser.shape(&units).dim)
        })
    }

    fn period_question(&self) -> Option<(usize, Date, Date, usize)> {
        let asks = |n| self.has_at(n, |p| matches!(p, CountQuestion));
        let join = |n| self.has_at(n, |p| matches!(p, PeriodJoin));
        let finished = |n| {
            self.get(n).is_none_or(|w| {
                w.alt.has(|p| matches!(p, Target)) && self.unit_after(n.saturating_add(1)).is_some()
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
            let era = self.has_at(next, |p| matches!(p, YearMark));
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
            self.duration_at(start)
                .then(|| year_at(start.saturating_add(1)))?
        });
        let index = before.map_or(start, |(_, n)| n);
        if let Some(month) = self.month(index).and_then(|m| i8::try_from(m).ok()) {
            let next = index.saturating_add(1);
            let after =
                next.saturating_add(usize::from(self.has_at(next, |p| matches!(p, ShareJoin))));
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
            let last = first.last_of_month().tomorrow().ok()?;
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
            && self.has_at(1, |p| matches!(p, Percentage))
            && self.has_at(2, |p| matches!(p, ShareJoin))
    }

    /// The position of a final percentage question, which asks for a ratio.
    /// Written fractions keep their ordinary multiplicative interpretation.
    pub fn share_end(&self, part: &Value) -> Option<usize> {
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
        let end = if self.words.get(last)?.alt.has(|r| matches!(r, AskShare)) {
            after
        } else if self.words.get(after)?.alt.has(|p| matches!(p, Percentage)) {
            after.saturating_add(1)
        } else {
            return None;
        };
        self.words.get(end).is_none().then_some(last)
    }
}
