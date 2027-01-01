//! Precedence climbing over a single set of lexical readings.
mod rates;

use crate::{algebra::*, lexicon::Sense, search::Result, words::Alternative, *};
use Production::*;
use unitcast_number::{One, ToPrimitive, integer};

#[derive(Clone, Copy)]
pub(crate) struct WordAt<'a> {
    pub token: &'a Token,
    pub alt: &'a Alternative,
    pub space: bool,
}
impl WordAt<'_> {
    fn multiplies(&self) -> bool {
        self.token.text == "*"
            || self
                .alt
                .uses
                .iter()
                .any(|s| matches!(s, Sense::Operator(Operator::Multiply)))
    }
}
pub(crate) struct Reader<'a> {
    pub parser: &'a Parser,
    pub query: &'a Query,
    pub words: Vec<WordAt<'a>>,
    pub at: usize,
    pub penalty: i32,
    pub literal_units: std::collections::BTreeSet<Span>,
    pub depth: u8,
    pub grouped: usize,
    pub as_exponent: bool,
    pub range_start: bool,
    pub elapsed: bool,
    probing_rate: bool,
    pub alternate_scope: Vec<usize>,
    group_target: Option<usize>,
    list_argument: bool,
}

impl<'a> Reader<'a> {
    pub fn new(parser: &'a Parser, query: &'a Query, words: Vec<WordAt<'a>>) -> Self {
        Self {
            parser,
            query,
            words,
            at: 0,
            penalty: 0,
            literal_units: Default::default(),
            depth: 0,
            grouped: 0,
            as_exponent: false,
            range_start: false,
            elapsed: false,
            probing_rate: false,
            alternate_scope: Vec::new(),
            group_target: None,
            list_argument: false,
        }
    }
    pub fn get(&self, n: usize) -> Option<WordAt<'a>> {
        self.words.get(self.at.saturating_add(n)).copied()
    }
    pub fn word(&self) -> Option<WordAt<'a>> {
        self.get(0)
    }
    pub fn token(&self) -> Option<&'a Token> {
        self.word().map(|w| w.token)
    }
    pub fn is(&self, sign: &str) -> bool {
        self.token().is_some_and(|t| t.text == sign)
    }
    pub fn has(&self, accept: impl Fn(Production) -> bool) -> bool {
        self.word().is_some_and(|w| w.alt.has(accept))
    }
    pub fn default(&self, accept: impl Fn(Production) -> bool) -> bool {
        self.parser.defaults.iter().copied().any(accept)
    }
    pub fn take(&mut self, sign: &str) -> bool {
        if self.is(sign) {
            self.step();
            true
        } else {
            false
        }
    }
    pub fn step(&mut self) {
        self.at = self.at.saturating_add(1)
    }
    pub fn span(&self) -> Span {
        self.token()
            .map(|t| t.span)
            .unwrap_or_else(|| self.previous())
    }
    pub fn previous(&self) -> Span {
        self.words
            .get(self.at.saturating_sub(1))
            .map(|w| w.token.span)
            .unwrap_or_default()
    }
    pub fn from(&self, span: Span) -> Span {
        span.union(self.previous())
    }
    pub fn failure(&self, reason: Reason) -> ParseError {
        error(
            if self.at >= self.words.len() {
                Reason::Incomplete
            } else {
                reason
            },
            self.span(),
        )
    }
    fn expected_closer(&self) -> ParseError {
        self.failure(if self.starts_value() || self.is("(") {
            Reason::MissingOperator
        } else {
            Reason::Syntax
        })
    }
    pub fn finish(&mut self) -> Result<(Node, i32, bool)> {
        let first = self.read_sentence();
        if first.is_ok()
            || self.words.len() > 64
            || first
                .as_ref()
                .is_err_and(|e| e.reason == Reason::TooComplex)
        {
            return first;
        }
        // A colon can also express a duration wherever a time of day
        // makes the expression invalid. Try that reading once.
        if self.words.iter().any(|w| w.token.text == ":")
            && !self.words.windows(3).enumerate().any(|(at, words)| {
                matches!(words, [n, hour, colon] if n.token.value().is_some() && hour.token.value().is_some() && colon.token.text == ":")
                    && !at.checked_sub(1).and_then(|i| self.words.get(i))
                        .and_then(|w| w.alt.unit)
                        .and_then(|i| self.parser.data.spellings.get(i))
                        .is_some_and(|u| u.written_before && self.starts_with_duration(u))
            })
            && !self.words.iter().any(|w| {
                w.alt.shifted
                    || w.alt
                        .roles()
                        .any(|p| matches!(p, (ClockPrefix | ClockSuffix, Some(1..12))))
            })
        {
            let mut other = Self::new(self.parser, self.query, self.words.clone());
            other.elapsed = true;
            if let Ok(result) = other.read_sentence() {
                self.literal_units = other.literal_units;
                return Ok(result);
            }
        }
        // Only try another scope when ordinary precedence cannot finish.
        // A unit on either side can belong to a complete sum, and a
        // comparison can be followed by a separate product.
        let positions = self
            .words
            .iter()
            .enumerate()
            .filter_map(|(i, w)| {
                let list_value = w.alt.uses.iter().any(|s| matches!(s, Sense::Constant(_)))
                    && i.checked_sub(1)
                        .and_then(|at| self.words.get(at))
                        .is_some_and(|before| before.token.value().is_some());
                // A divisor introduced by a conversion word can apply to
                // a total, leaving the preceding price without a divisor.
                let outer_divisor = w.alt.has(|p| matches!(p, JoinUnits))
                    && self.converts(w.token)
                    && self
                        .words
                        .get(i.saturating_add(1))
                        .is_some_and(|u| u.alt.unit.is_some())
                    && self
                        .words
                        .iter()
                        .take(i)
                        .any(|t| t.alt.has(|p| matches!(p, LeadingRate)));
                (list_value
                    || outer_divisor
                    || w.alt
                        .has(|p| matches!(p, WholeSums | ChangePercent | AskShare)))
                .then_some(i)
            })
            .take(4)
            .collect::<Vec<_>>();
        let paths = 1usize
            .checked_shl(positions.len() as u32)
            .unwrap_or_default();
        for path in 1..paths {
            let mut other = Self::new(self.parser, self.query, self.words.clone());
            other
                .alternate_scope
                .extend(positions.iter().enumerate().filter_map(|(bit, i)| {
                    (path.checked_shr(bit as u32).unwrap_or_default() & 1 != 0).then_some(*i)
                }));
            if let Ok(result) = other.read_sentence() {
                self.literal_units = other.literal_units;
                return Ok(result);
            }
        }
        // An adjacent unit usually measures the preceding group or the
        // function argument. If that fails, try it once as the target
        // of the entire expression instead.
        let incompatible = first
            .as_ref()
            .is_err_and(|e| e.reason == Reason::IncompatibleUnits);
        if self.default(|p| matches!(p, AdjacentTarget))
            && let Some(end) = self
                .words
                .windows(2)
                .enumerate()
                .rev()
                .find_map(|(i, pair)| {
                    let [last, unit] = pair else { return None };
                    unit.alt.unit?;
                    // A fractional suffix can finish a quantity before a
                    // target if it cannot start the next denomination.
                    if last.alt.has(|r| matches!(r, PartSuffix)) && last.alt.number_word().is_some()
                    {
                        return Some(i);
                    }
                    // A symbol can also be a conversion word following
                    // an amount with an implied smaller part.
                    if last.token.value().is_some()
                        && (i.saturating_add(2) == self.words.len()
                            || self.words.get(i.saturating_add(2)).is_some_and(|w| {
                                w.alt.correction && w.alt.has(|r| matches!(r, TargetList))
                            }))
                        && self.converts(unit.token)
                        && let Some(previous) = i.checked_sub(1).and_then(|j| self.words.get(j))
                        && let Some(name) = previous
                            .alt
                            .unit
                            .and_then(|id| self.parser.data.spellings.get(id))
                        && let [(id, 1)] = name.reading.factors.as_slice()
                        && self
                            .parser
                            .data
                            .units
                            .get(id)
                            .is_some_and(|u| u.part.is_some())
                    {
                        return Some(i);
                    }
                    if !incompatible {
                        return None;
                    }
                    let call = last.token.value().is_some()
                        && i.checked_sub(1)
                            .and_then(|j| self.words.get(j))
                            .is_some_and(|w| {
                                w.alt
                                    .uses
                                    .iter()
                                    .any(|s| matches!(s,Sense::Function(f) if !f.after))
                                    || w.token.text == "^"
                                        && self.words.iter().take(i).any(|head| {
                                            head.alt.uses.iter().any(
                                                |s| matches!(s, Sense::Function(f) if !f.after),
                                            )
                                        })
                            });
                    (last.token.text == ")" || call).then_some(i)
                })
        {
            let mut other = Self::new(self.parser, self.query, self.words.clone());
            other.group_target = Some(end.saturating_add(1));
            if let Ok(result) = other.read_sentence()
                && matches!(
                    result.0.kind,
                    Expr::Convert(_, crate::Target::Unit(_) | crate::Target::Units(_), _)
                )
            {
                self.literal_units = other.literal_units;
                return Ok(result);
            }
        }
        first
    }
    // A final variadic name binds the complete list. Keep the name outside
    // the last expression so it does not attach to just the last argument.
    fn sentence_value(&mut self) -> Result<Value> {
        if self.alternate_scope.is_empty()
            && self.group_target.is_none()
            && !self.elapsed
            && let Some(value) = self.rate_chain()
        {
            self.at = self.words.len();
            return Ok(value);
        }
        let Some(function) = self.words.last().and_then(|word| {
            word.alt.uses.iter().find_map(|sense| {
                if let Sense::Function(name) = sense
                    && name.after
                    && name.function.arity().is_none()
                {
                    Some(name.function)
                } else {
                    None
                }
            })
        }) else {
            return self.expression(CONVERSION);
        };
        let start = self.span();
        let last = self
            .words
            .pop()
            .ok_or_else(|| self.failure(Reason::Syntax))?;
        let mut arguments = Vec::new();
        let result = loop {
            match self.expression(CONVERSION) {
                Ok(value) => arguments.push(value),
                Err(err) => break Err(err),
            }
            if self.word().is_none() {
                let end = last.token.span;
                break self.call(function, arguments, start.union(end), end);
            }
            if !self.take(",") && !self.take(";") {
                break Err(self.failure(Reason::Syntax));
            }
        };
        self.words.push(last);
        if result.is_ok() {
            self.step()
        }
        result
    }

    fn read_sentence(&mut self) -> Result<(Node, i32, bool)> {
        let mut value = self.sentence_value().map_err(|mut e| {
            if e.reason == Reason::IncompatibleUnits
                && let Some(first) = self.words.first()
                && first.token.text == "("
                && self
                    .words
                    .get(1)
                    .is_some_and(|t| t.token.span.start == e.span.start)
            {
                e.span.start = first.token.span.start
            }
            if e.reason == Reason::Syntax
                && self
                    .words
                    .iter()
                    .any(|w| w.token.span == e.span && w.alt.zone.is_some())
            {
                e.reason = Reason::UnknownWord
            }
            e
        })?;
        if let Some(w) = self.word() {
            if self.unit().is_some_and(|u| !u.written_after) && self.get(1).is_none() {
                return Err(self.failure(Reason::UnknownWord));
            }
            let missing = self.starts_value()
                || self.is("(")
                || self.unit().is_some_and(|u| u.written_before)
                    && self.get(1).is_some_and(|w| w.token.value().is_some());
            let reason = if missing {
                Reason::MissingOperator
            } else if w.alt.zone.is_some() {
                Reason::UnknownWord
            } else {
                Reason::Syntax
            };
            return Err(self.failure(reason));
        }
        if value.discount.is_some() {
            value = self.remaining_percent(value)?
        }
        if value.kind() == Kind::Part {
            return Err(incompatible(value.span()));
        }
        if value.kind() == Kind::Time {
            value = self.resolve_time(value)?
        }
        let count = if value.plain() {
            0
        } else if self.parser.dimensions.contains(&value.shape.dim)
            || value.kind() != Kind::Quantity
        {
            1
        } else {
            value
                .shape
                .above
                .len()
                .saturating_add(value.shape.below.len())
        };
        self.penalty = self
            .penalty
            .saturating_add((count as f64 * 73.69656) as i32);
        Ok((
            *value.node,
            self.penalty,
            self.parser.dimensions.contains(&value.shape.dim),
        ))
    }
    // A single implied count belongs to the numerator alone.
    fn implied_rate(&mut self) -> Result<Value> {
        let one = self.implied_one()?;
        if self.unit_after(1).is_none() {
            return Ok(one);
        }
        self.step();
        let divisor = self.read_units(false, true)?;
        self.per_unit(one, divisor.list)
    }
    // A form marked for conversion can also be an ordinary unit in a
    // second language. The mark can complete a preceding quantity.
    fn marked_target(&self, token: &Token) -> bool {
        self.parser
            .words
            .get(&folded_key(&token.text))
            .is_some_and(|words| {
                words
                    .iter()
                    .any(|w| matches!(w.sense, Sense::Role(TargetForm, _)))
            })
    }
    fn after_fraction(&self, value: &Value) -> bool {
        value.part()
            && self
                .words
                .get(self.at.saturating_sub(1))
                .and_then(|w| w.alt.number_word())
                .is_some_and(|n| n.kind == NumberWordKind::Fraction)
            && self
                .words
                .iter()
                .take(self.at)
                .any(|w| w.alt.unit.is_some())
            && self.token().is_some_and(|t| self.marked_target(t))
    }
    /// A possible adjacent amount has no connecting operator. An
    /// unfinished function or power alone cannot supply that amount.
    fn adjacent_value(&mut self, level: u8) -> Result<Value> {
        let start = self.span();
        self.expression(level).map_err(|issue| {
            if issue.reason == Reason::Incomplete
                && let Some(end) = self.words.last()
            {
                if end
                    .alt
                    .uses
                    .iter()
                    .any(|s| matches!(s, Sense::Function(f) if !f.after))
                    && self
                        .parser
                        .entries(&folded_key(&end.token.text))
                        .next()
                        .is_none()
                {
                    return error(Reason::MissingOperator, end.token.span);
                }
                if end.token.text == "^" {
                    return error(Reason::MissingOperator, start);
                }
            }
            issue
        })
    }
    fn starts_value(&self) -> bool {
        self.word().is_some_and(|w| {
            matches!(w.token.kind, TokenKind::Number(_) | TokenKind::Fraction(..))
                || w.alt.uses.iter().any(|s| {
                    matches!(
                        s,
                        Sense::Number(_)
                            | Sense::Function(_)
                            | Sense::Constant(_)
                            | Sense::Month(_)
                            | Sense::Weekday(_)
                    )
                })
                || w.alt.has(|r| {
                    matches!(
                        r,
                        RelativeDay
                            | CurrentMoment
                            | WeekOffset(_)
                            | WeekdayShift(_)
                            | ClockHour(_)
                            | ImpliedOne
                            | ClockPrefix
                            | LeadingPercentage
                    )
                })
        })
    }
    pub fn expression(&mut self, min: u8) -> Result<Value> {
        // A call may recurse through a list, a sign and another call.
        // Keep the entire chain within the same budget as grouped units.
        if self.depth >= 40 {
            return Err(self.failure(Reason::TooComplex));
        }
        self.depth = self.depth.saturating_add(1);
        let value = self.read_expression(min);
        self.depth = self.depth.saturating_sub(1);
        value
    }
    fn read_expression(&mut self, min: u8) -> Result<Value> {
        let start = self.at;
        let mut left = self.primary()?;
        let mut pending_sides = Vec::new();
        let mut suffix_end = None;
        // A leading divisor can take a ratio as its numerator.
        let in_numerator = min == PHRASE
            && start
                .checked_sub(1)
                .and_then(|i| self.words.get(i))
                .is_some_and(|word| word.alt.has(|p| matches!(p, UnitFirst)));
        while let Some(w) = self.word() {
            // A following discount describes the completed interval.
            // Its percentage is outside the final clock reading.
            if min == SUM
                && (left.kind() == Kind::Time || left.plain())
                && start
                    .checked_sub(1)
                    .and_then(|i| self.words.get(i))
                    .is_some_and(|opening| opening.alt.has(|p| matches!(p, RangeMiddle)))
                && (w.alt.has(|p| matches!(p, DecreaseMark | DecreasePrefix))
                    || w.token.value().is_some()
                        && self
                            .get(1)
                            .is_some_and(|u| u.alt.has(|p| matches!(p, Percentage))))
            {
                break;
            }
            if self.list_argument && min == UNARY && w.alt.has(|p| matches!(p, TargetList)) {
                break;
            }
            if min <= JOIN
                && !left.each
                && left.kind() == Kind::Quantity
                && w.alt.has(|p| matches!(p, AmountEach))
                && self.get(1).is_none_or(|next| {
                    next.token.text == ")"
                        || matches!(next.token.text.as_str(), "+" | "-" | "*" | "/")
                        || next.alt.has(|p| {
                            matches!(
                                p,
                                JoinUnits | Infix(..) | Production::Target | SuffixRelation(..)
                            )
                        })
                })
            {
                self.step();
                left.each = true;
                continue;
            }
            if min <= NEIGHBOUR && self.starts_temporal_relation(&left) {
                left = self.temporal_relation(left)?;
                continue;
            }
            if min <= CONVERSION && left.moment() && self.relative_endpoint(0) {
                self.step();
                let right = self.expression(SUM)?;
                left = self.range(left, right)?;
                continue;
            }
            if self.range_start
                && left.moment()
                && matches!(left.node.kind, Expr::Binary(..))
                && w.token.value().is_some()
            {
                break;
            }
            if min <= JOIN
                && left.kind() == Kind::Date
                && let Some(time) = self.leading_clock(true).map_err(|mut err| {
                    if err.reason == Reason::InvalidNumber
                        && err.span.start == w.token.span.start
                        && (Span {
                            start: left.span().end,
                            end: err.span.start,
                        })
                        .text(&self.query.text)
                        .is_some_and(|gap| {
                            gap.trim().chars().all(|c| c == ',')
                                || !gap.starts_with(char::is_whitespace)
                                    && gap.ends_with(char::is_whitespace)
                                    && self
                                        .parser
                                        .words
                                        .get(&folded_key(&format!("_{}", gap.trim_end())))
                                        .is_some_and(|words| {
                                            words
                                                .iter()
                                                .any(|w| matches!(w.sense, Sense::Role(Ignore, _)))
                                        })
                        })
                        && (w.token.value().is_some()
                            || self
                                .clock_role(w, |r| matches!(r, ClockPrefix | Meridiem(_) | Night)))
                    {
                        err.span = left.span().union(err.span);
                    }
                    err
                })?
            {
                left = self.combine_moment(left, time)?;
                continue;
            }
            if w.alt.has(|p| matches!(p, ImpliedOne)) && self.get(1).is_none() {
                return Err(self.failure(Reason::Incomplete));
            }
            if w.alt.multiple
                && matches!(left.node.kind, Expr::Convert(..))
                && !left.grouped
                && !(left.moment()
                    && w.alt.has(|p| matches!(p, Production::Target))
                    && self.get(1).is_some_and(|n| n.alt.zone.is_some()))
                && !(w.alt.has(|p| matches!(p, Production::Target))
                    && self.get(1).is_some_and(|n| n.alt.unit.is_some())
                    && !self.next_target())
            {
                if !w.alt.has(|r| matches!(r, Infix(CONVERSION | PRODUCT, ..)))
                    || !self
                        .get(1)
                        .is_some_and(|n| n.token.value().is_some() || n.alt.number_word().is_some())
                {
                    return Err(self.failure(Reason::Syntax));
                }
                // A conversion before a new quantity is secondary to a
                // rate whose denominator the new quantity cancels.
                self.penalty = self.penalty.saturating_add(15_000);
            }
            // A denominator suffix must introduce a numerator, not a
            // following sum. A case ending can have both readings.
            if w.alt.has(|p| matches!(p, UnitFirst))
                && self.get(1).is_some_and(|next| {
                    next.alt
                        .uses
                        .iter()
                        .any(|s| matches!(s, Sense::Operator(Operator::Add | Operator::Subtract)))
                })
            {
                return Err(self.failure(Reason::Syntax));
            }
            if min <= PHRASE && w.alt.multiple && w.alt.has(|p| matches!(p, UnitFirst)) {
                self.penalty = self.penalty.saturating_sub(300);
            }
            if min == PHRASE
                && left.discount.is_some()
                && start
                    .checked_sub(1)
                    .and_then(|i| self.words.get(i))
                    .is_some_and(|prev| prev.alt.has(|p| matches!(p, ReverseScale)))
            {
                break;
            }
            if min == PRODUCT
                && left.discount.is_some()
                && !(w.token.kind == TokenKind::Word
                    && self
                        .words
                        .get(start)
                        .is_some_and(|t| t.alt.has(|p| matches!(p, DecreasePrefix))))
                && !self.has(|p| matches!(p, ScalePart))
                && self.has(|p| matches!(p, Infix(CONVERSION | PRODUCT | SUM, ..)))
            {
                left = self.remaining_percent(left)?;
                break;
            }
            if min <= PHRASE
                && left.discount.is_some()
                && (self.starts_value()
                    || self.unit().is_some_and(|u| u.written_before)
                    || self.has(|p| matches!(p, Infix(..) | DecreaseMark | RangeStartSuffix)))
            {
                if self.has(|r| matches!(r, Infix(..) | DecreaseMark | RangeStartSuffix)) {
                    if self.has(|p| matches!(p, RangeStartSuffix)) {
                        self.penalty = self.penalty.saturating_sub(100);
                    }
                    self.step()
                }
                let base = self.expression(PHRASE)?;
                left = self.reduction(base, left)?;
                continue;
            }
            if min <= PHRASE && left.part() && self.has(|p| matches!(p, DecreaseMark)) {
                self.step();
                let base = self.expression(PHRASE)?;
                left = self.reduction(base, left)?;
                continue;
            }
            if min <= PHRASE && self.has(|p| matches!(p, DecreasePrefix)) {
                let part = self.leading_discount()?;
                left = self.reduction(left, part)?;
                continue;
            }
            if min <= PHRASE
                && left.kind() == Kind::Percent
                && self.has(|p| matches!(p, OptionalDecrease))
                && (self.get(1).is_none()
                    || (self.unit_after(1).is_some() && self.get(2).is_none()))
                && start
                    .checked_sub(1)
                    .and_then(|i| self.words.get(i))
                    .is_some_and(|prev| {
                        prev.token.text == "-"
                            || prev
                                .alt
                                .uses
                                .iter()
                                .any(|s| matches!(s, Sense::Operator(Operator::Subtract)))
                    })
            {
                self.step();
                break;
            }
            if self.range_start
                && left.kind() == Kind::Date
                && self.starts_value()
                && self.get(1).is_some_and(|w| w.alt.unit.is_some())
            {
                break;
            }
            if self.range_start && self.has(|p| matches!(p, RangeMiddle)) {
                break;
            }
            if self.is(",")
                && left.kind() == Kind::Date
                && self.get(1).is_some_and(|w| {
                    w.token.value().is_some()
                        || w.alt
                            .has(|r| matches!(r, ClockHour(_) | ClockPrefix | Meridiem(_) | Night))
                })
            {
                self.step();
                continue;
            }
            if self.is(")") || self.is(",") || self.is(";") {
                break;
            }
            if min <= NEIGHBOUR
                && self.has(|p| {
                    matches!(p, RelativeSuffix(_) | PartSuffix)
                        || matches!(p, RangeEndSuffix)
                            && (left.moment() || !w.alt.has(|r| matches!(r, Infix(..))))
                })
                && !(self.has(|p| matches!(p, ReverseScale))
                    && self.get(1).is_some_and(|w| w.token.value().is_some()))
                && !self.word().is_some_and(|w| {
                    w.alt.number_word().is_some()
                        && self.group_target != Some(self.at.saturating_add(1))
                        && self.get(1).is_some_and(|n| {
                            n.alt.unit.is_some() && !n.alt.has(|r| matches!(r, TargetForm))
                        })
                })
            {
                left = self.suffix_time(left)?;
                continue;
            }
            if min <= PHRASE
                && !left.moment()
                && w.alt
                    .has(|p| matches!(p, SuffixRelation(..) | RangeStartSuffix))
                && self
                    .get(1)
                    .is_some_and(|v| v.token.value().is_some() || v.alt.number_word().is_some())
                && (2..=3).any(|offset| {
                    self.get(offset).is_some_and(|t| {
                        t.alt.has(|p| matches!(p, DecreaseSuffix | RemainingTenths))
                    })
                })
            {
                self.step();
                let part = self.expression(JOIN)?;
                left = self.reduction(left, part)?;
                continue;
            }
            if min <= CONVERSION
                && self.is_interval(&left)
                && (left.moment() || self.operator().is_none())
            {
                let paired = self.has(|r| matches!(r, PairedRange));
                let end = self.has(|r| matches!(r, RangeEnd));
                let mark = self.span();
                self.step();
                let endpoint = if left.moment() && !self.has(|r| matches!(r, CurrentMoment)) {
                    JOIN
                } else {
                    SUM
                };
                let right = self.expression(endpoint)?;
                if paired && left.kind() != right.kind() {
                    return Err(error(Reason::Syntax, mark));
                }
                if !end && left.plain() && right.plain() {
                    return Err(incompatible(left.span().union(right.span())));
                }
                left = self.range(left, right)?;
                continue;
            }
            if min <= CONVERSION
                && (self.is("→")
                    || self.has(|p| matches!(p, Production::Target)) && self.next_target())
            {
                self.step();
                if w.alt.multiple && !self.word().is_some_and(|next| next.alt.zone.is_some()) {
                    if matches!(left.node.kind, Expr::Convert(..)) {
                        return Err(error(Reason::Syntax, w.token.span));
                    }
                    self.penalty = self
                        .penalty
                        .saturating_sub(4500)
                        .saturating_add(w.token.span.start.min(100) as i32);
                } else {
                    self.penalty = self.penalty.saturating_sub(500)
                }
                left = self.target(left, true)?;
                self.end_of_conversion()?;
                continue;
            }
            if let Some(operator) = self.operator()
                && !(left.plain() && self.has(|p| matches!(p, Sides)))
                && !self.has(|p| matches!(p, LeadingRate))
                && !(left.plain() && self.has(|p| matches!(p, ScalePart)))
            {
                let precedence = if matches!(operator, Operator::Add | Operator::Subtract) {
                    SUM
                } else {
                    PRODUCT
                };
                if precedence < min {
                    break;
                }
                self.step();
                if operator == Operator::Divide
                    && self.unit_start()
                    && self.unit_after(0).is_some()
                    && self.unit().is_none_or(|u| {
                        u.reading.count.is_one() || !self.default(|p| matches!(p, AdjacentTarget))
                    })
                {
                    let units = self.read_units(false, true)?;
                    left = self.per_unit(left, units.list)?;
                    continue;
                }
                if operator == Operator::Divide && self.is("(") && self.unit_after(1).is_some() {
                    self.step();
                    let units = self.read_units(false, false)?;
                    if !self.take(")") {
                        return Err(self.failure(Reason::Syntax));
                    }
                    let list = units
                        .list
                        .into_iter()
                        .map(|mut f| {
                            f.exponent = f.exponent.saturating_neg();
                            f
                        })
                        .collect();
                    left = self.per_unit(left, list)?;
                    continue;
                }
                // A conversion normally concludes the expression. When
                // arithmetic follows, favour a reading as a compound unit.
                if matches!(left.node.kind, Expr::Convert(..)) {
                    self.penalty = self.penalty.saturating_add(15_000);
                }
                // A final zero factor can be followed by a marked
                // conversion of the product, even if another language
                // uses the same spelling as an ordinary quantity.
                if min <= CONVERSION
                    && matches!(operator, Operator::Multiply | Operator::Divide)
                    && let Some([zero, target]) = self.words.get(self.at..)
                    && zero.token.value().is_some_and(|n| n == &integer(0))
                    && let Some(unit) = self.unit_after(1)
                    && !left.shape.dim.is_none()
                    && !self
                        .words
                        .iter()
                        .take(self.at)
                        .any(|w| w.alt.unit.is_some() && w.alt.cost > 0)
                    && self
                        .parser
                        .shape(&self.spelled(unit, target.token.span, 1))
                        .dim
                        == left.shape.dim
                    && self.marked_target(target.token)
                {
                    let scalar = self
                        .read_number()?
                        .ok_or_else(|| self.failure(Reason::Syntax))?;
                    let product = self.binary(operator, left, scalar)?;
                    left = self.target(product, true)?;
                    continue;
                }
                let mut rhs = self.expression(precedence.saturating_add(1))?;
                // A discount without its own price is the remaining
                // percentage. A phrase with a price is already a sum.
                if rhs.discount.is_some() && operator != Operator::Subtract {
                    rhs = self.remaining_percent(rhs)?;
                }
                // After a duration instead of an opening time, a marked
                // time unit measures the second term of the subtraction.
                if operator == Operator::Subtract
                    && !left.moment()
                    && rhs.plain()
                    && self.has(|p| matches!(p, TargetForm))
                    && let Some(unit) = self.unit()
                    && self.starts_with_duration(unit)
                {
                    let factors = self.spelled(unit, self.span(), 1);
                    if self.parser.shape(&factors).dim == left.shape.dim {
                        self.step();
                        rhs = self.attach(rhs, factors, unit.part, &unit.reading.count)?;
                    }
                }
                let span = left.span().union(self.previous());
                let result = self.binary(operator, left, rhs);
                left = result.map_err(|mut e| {
                    if e.reason == Reason::IncompatibleUnits {
                        e.span = span
                    }
                    e
                })?;
                continue;
            }
            if self.has(|p| matches!(p, ImpliedOne))
                && left.plain()
                && !self.has(|r| matches!(r, UnitQuestion))
                && self.get(1).is_some_and(|w| w.alt.number_word().is_some())
            {
                return Err(self.failure(Reason::MissingOperator));
            }
            if self.has(|p| matches!(p, JoinUnits))
                && self.unit_after(1).is_some_and(|s| s.reading.count.is_one())
            {
                // A name joined to a number binds to that number before
                // a separate target. A quotient is still possible when
                // there is no compatible target.
                if !w.space
                    && left.plain()
                    && self.get(1).is_some_and(|unit| unit.space)
                    && self
                        .parser
                        .entries(&folded_key(&w.token.text))
                        .any(|(_, u)| u.written_after)
                {
                    self.penalty = self.penalty.saturating_add(10_000);
                }
                if min > PRODUCT && !self.has(|p| matches!(p, ImpliedOne)) {
                    break;
                }
                self.step();
                let units = self.read_units(false, true)?;
                left = self.per_unit(left, units.list)?;
                continue;
            }
            if min <= PHRASE
                && !left.plain()
                && self
                    .unit()
                    .is_some_and(|u| u.reading.factors.iter().all(|(_, n)| *n < 0))
            {
                if let Some(u) = self.unit()
                    && !u.written_after
                    && self.get(1).is_none_or(|w| w.token.text == ")")
                {
                    let positive = self.spelled(u, self.span(), -1);
                    let dimension = self.parser.shape(&positive).dim;
                    // A trailing target belongs to the entire query.
                    // An unrelated divisor still measures a grouped price.
                    // A prefix cannot give a final amount its opposite
                    // unit or add the same divisor twice to a price.
                    if (dimension == left.shape.dim || left.shape.below.contains(&dimension))
                        && (self.get(1).is_some()
                            || matches!(u.reading.factors.as_slice(), [(id, -1)]
                                if self.has_plain_spelling(&w.token.text, id)))
                    {
                        return Err(self.failure(Reason::Syntax));
                    }
                    if dimension == left.shape.dim {
                        self.step();
                        let total = left.span().union(self.previous());
                        left = self.convert(left, crate::Target::Unit(positive), total)?;
                        continue;
                    }
                }
                let units = self.read_units(false, false)?;
                left = self.per_unit(left, units.list)?;
                continue;
            }
            if self.time_question(&left)? {
                self.step();
                continue;
            }
            let operation = w.alt.roles().find_map(|(part, _)| {
                if let Infix(level, right, apply) = part {
                    Some((level, right, apply))
                } else {
                    None
                }
            });
            if let Some((level, right, apply)) = operation {
                let (level, right) = if self.alternate_scope.contains(&self.at) {
                    (CONVERSION, SUM)
                } else {
                    (level, right)
                };
                if level < min
                    && !(min == PHRASE
                        && left.kind() == Kind::Date
                        && w.alt.has(|r| matches!(r, LeadingRate)))
                {
                    break;
                }
                self.step();
                if w.alt.has(|r| matches!(r, ShareJoin))
                    && let Some((end, action)) = self.share_end(&left)
                {
                    let right = self.expression(self.whole_level())?;
                    if self.at == end {
                        if action == Action::Share {
                            self.step();
                        }
                        left = self.apply(action, left, right)?;
                    } else {
                        // No final question belongs to this part. Leave
                        // any intervening terms for the outer expression.
                        left = self.binary(Operator::Multiply, left, right)?;
                    }
                    continue;
                }
                let bare_side = w.alt.multiple
                    && w.alt.has(|r| matches!(r, Sides))
                    && (left.plain() || left.kind() == Kind::Angle)
                    && self.unit().is_some()
                    && self.get(1).is_none();
                let bare_rate = w.alt.has(|r| matches!(r, Lasting))
                    && left.shape.rate()
                    && self.unit().is_some()
                    && self
                        .get(1)
                        .is_some_and(|n| n.alt.has(|p| matches!(p, JoinUnits)))
                    && self.unit_after(2).is_some();
                let bare_amount = w.alt.has(|r| matches!(r, Lasting))
                    && !(w.alt.multiple
                        && self.get(1).is_none()
                        && !left.shape.rate()
                        && self
                            .parser
                            .words
                            .get(&folded_key(&w.token.text))
                            .is_some_and(|words| {
                                words
                                    .iter()
                                    .any(|x| matches!(x.sense, Sense::Role(JoinUnits, _)))
                            }))
                    && self.unit().is_some()
                    && self.get(1).is_none_or(|n| {
                        n.alt.has(|p| matches!(p, Production::Target))
                            || n.space
                                && self.default(|r| matches!(r, AdjacentTarget))
                                && self.unit_after(1).is_some()
                    })
                    && !self.converts(w.token);
                // A connector between two bare units normally joins them.
                // Supplying an implicit count is the secondary reading.
                if (bare_amount || bare_rate) && w.alt.multiple {
                    self.penalty = self.penalty.saturating_add(400);
                }
                if w.alt.multiple
                    && !bare_side
                    && !bare_amount
                    && !bare_rate
                    && self.unit().is_some_and(|s| s.reading.count.is_one())
                    && self.get(1).is_none_or(|n| n.token.value().is_none())
                {
                    return Err(self.failure(Reason::Syntax));
                }
                if left.kind() == Kind::Percent && w.alt.multiple && level == PHRASE {
                    self.penalty = self.penalty.saturating_sub(800);
                }
                let right_start = self.at;
                // A unit price can itself be multiplied by a count.
                // A final monetary unit then converts the total.
                let count_before_target = (left.each && w.alt.has(|r| matches!(r, Lasting))
                    || w.alt.has(|r| matches!(r, Sides)) && self.words.iter().take(start)
                        .any(|prior|prior.alt.has(|r| matches!(r,LeadingRate))))
                    && self.price(&left) && self.get(2).is_none()
                    && self.token().is_some_and(|t| t.value().is_some())
                    && self.unit_after(1).is_some_and(|entry| matches!(entry.reading.factors.as_slice(),
                        [(id,1)] if self.parser.data.units.get(id).is_some_and(|u|u.standard.is_some())));
                let mut rhs = if count_before_target {
                    self.read_number()?
                        .ok_or_else(|| self.failure(Reason::Syntax))?
                } else if bare_rate {
                    self.implied_rate()?
                } else if bare_side
                    || bare_amount
                    || w.alt.has(|r| matches!(r, Lasting))
                        && self.unit().is_some()
                        && self.get(1).is_none()
                        && (left.shape.rate()
                            || matches!(&left.node.kind,
                            Expr::Binary(Operator::Subtract, a, b)
                                if matches!(a.kind, Expr::Time(..) | Expr::Moment(..) | Expr::Date(_))
                                    && matches!(b.kind, Expr::Time(..) | Expr::Moment(..) | Expr::Date(_))))
                {
                    self.implied_one()?
                } else {
                    self.expression(right)?
                };
                if rhs.discount.is_some() && w.alt.has(|p| matches!(p, ScalePart)) && left.plain() {
                    left = self.binary(Operator::Multiply, left, self.remaining_percent(rhs)?)?;
                    continue;
                }
                if rhs.discount.is_some()
                    || w.alt.has(|p| matches!(p, ReverseScale))
                        && rhs.kind() == Kind::Percent
                        && matches!(rhs.node.kind, Expr::Negate(_))
                {
                    left = self.reduction(left, rhs)?;
                    continue;
                }
                if w.alt.has(|p| matches!(p, ReverseScale)) {
                    left = self.binary(Operator::Multiply, rhs, left)?;
                    continue;
                }
                if level == PRODUCT
                    && rhs.grouped
                    && w.alt.has(|p| matches!(p, LeadingRate))
                    && self.is("/")
                    && self.unit_after(1).is_some()
                {
                    self.step();
                    let units = self.read_units(false, true)?.list;
                    rhs = self.per_unit(rhs, units)?;
                }
                if left.each || rhs.each {
                    if !w.alt.has(|r| matches!(r, MakesTotal)) {
                        return Err(error(Reason::Syntax, w.token.span));
                    }
                    left = self.total_each(left, rhs)?;
                    continue;
                }
                if level == PRODUCT
                    && w.alt.has(|r| matches!(r, WholeSums | WholeProduct(_)))
                    && let Some(rate) = self.whole_rate(&left, &rhs, right_start, w.alt)
                {
                    rhs = rate;
                }
                let facts = self.facts(&left, &rhs);
                if w.alt.multiple
                    && facts.reverse_cancels
                    && self.word().is_none()
                    && (!facts.left_rate || w.alt.has(|p| matches!(p, LeadingRate)))
                    && w.alt.has(|r| matches!(r, LeadingRate | Lasting))
                {
                    self.penalty = self.penalty.saturating_sub(
                        if facts.exact_below || w.alt.has(|p| matches!(p, LeadingRate)) {
                            4000
                        } else {
                            2700
                        },
                    );
                }
                if (!w.alt.multiple
                    || w.alt.has(|p| matches!(p, LeadingRate))
                        && facts.reverse_cancels
                        && self.has(|p| matches!(p, Production::Target)))
                    && (facts.cancels
                        || facts.reverse_cancels
                        || facts.numerator && w.alt.has(|p| matches!(p, LeadingRate)))
                    && (!w.alt.has(|p| matches!(p, LeadingRate))
                        || facts.right_rate
                        || facts.left_rate)
                    && (w.alt.has(|p| matches!(p, LeadingRate))
                        || !self.word().is_some_and(|t| t.alt.multiple))
                {
                    let single_rate = (self.word().is_none()
                        || self.target_start(false) && self.get(1).is_none())
                        && self.depth == 1
                        && self
                            .words
                            .first()
                            .is_some_and(|t| t.token.span.start == left.span().start)
                        && matches!(left.node.kind, Expr::Quantity(..))
                        && matches!(rhs.node.kind, Expr::Quantity(..))
                        && facts.left_rate != facts.right_rate
                        // An ambiguous denominator can instead convert
                        // the numerator of the quotient already read.
                        && !self.words.iter().skip(right_start).any(|term| {
                            term.alt.multiple && term.alt.has(|r| matches!(r, JoinUnits))
                        });
                    let bonus = if (single_rate || self.has(|r| matches!(r, Production::Target)))
                        && (w.alt.has(|r| matches!(r, Lasting | LeadingRate)))
                    {
                        18_000
                    } else if facts.reverse_cancels && facts.exact_below && self.word().is_none() {
                        5500
                    } else {
                        3000
                    };
                    self.penalty = self.penalty.saturating_sub(bonus)
                }
                if facts.right_written
                    && self.word().is_some_and(|t| t.alt.multiple)
                    && w.alt.has(|p| matches!(p, Lasting))
                {
                    self.penalty = self.penalty.saturating_add(200)
                }
                let action = if w.alt.has(|p| matches!(p, ShareJoin))
                    && facts.left_quantity
                    && facts.right_quantity
                    && facts.same
                {
                    Action::Divide
                } else {
                    apply(&facts)
                };
                if action == Action::Skip && w.alt.has(|r| matches!(r, AmountEach)) {
                    // A number after the marker is a possible count.
                    // Its unit prevents that reading. A prefix instead
                    // needs an operator before the amount starts.
                    if self
                        .words
                        .get(right_start)
                        .is_some_and(|w| w.token.value().is_some())
                    {
                        return Err(error(Reason::Syntax, self.previous()));
                    }
                    return Err(error(
                        Reason::MissingOperator,
                        self.words
                            .get(right_start)
                            .map_or(rhs.span(), |w| w.token.span),
                    ));
                }
                // Moving a denominator outside the operation is only
                // valid when the remaining numerator prices one unit.
                if w.alt.has(|p| matches!(p, LeadingRate))
                    && self.alternate_scope.contains(&self.at)
                    && self.has(|p| matches!(p, JoinUnits))
                {
                    if action != Action::UnitPrice {
                        return Err(incompatible(left.span().union(rhs.span())));
                    }
                    // A directly applicable written rate always wins.
                    self.penalty = self.penalty.saturating_add(100_000);
                }
                // A rate applied to its written denominator suggests a price
                // when its numerator can be read as an exchange unit.
                if action == Action::Multiply
                    && facts.denominator
                    && facts.right_rate
                    && w.alt.has(|r| matches!(r, LeadingRate))
                    && rhs.units.iter().any(|f| {
                        f.exponent > 0
                            && self
                                .parser
                                .data
                                .units
                                .get(&f.id)
                                .is_some_and(|u| u.standard.is_some())
                    })
                {
                    self.penalty = self.penalty.saturating_sub(100);
                }
                if action == Action::UnitPrice
                    && w.alt.multiple
                    && !rhs
                        .units
                        .first()
                        .and_then(|f| self.parser.data.units.get(&f.id))
                        .is_some_and(|u| u.standard.is_some())
                {
                    self.penalty = self.penalty.saturating_add(100_000);
                }
                if w.alt.has(|p| matches!(p, Sides)) {
                    if facts.right_plain || facts.same && facts.side && !facts.left_plain {
                        self.penalty = self.penalty.saturating_sub(180);
                    }
                    if facts.right_plain
                        && facts.left_plain
                        && self.has(|p| matches!(p, Sides))
                        && !left.grouped
                    {
                        pending_sides.push(left);
                        left = rhs;
                        continue;
                    }
                    if !pending_sides.is_empty() {
                        pending_sides.push(left);
                        let mut sides = pending_sides
                            .drain(..)
                            .map(|mut side| {
                                if action == Action::EqualSides {
                                    side = self.attach(
                                        side,
                                        rhs.units.clone(),
                                        false,
                                        &Fraction::one(),
                                    )?
                                }
                                Ok(side)
                            })
                            .collect::<Result<Vec<_>>>()?
                            .into_iter();
                        left = sides.next().ok_or_else(|| self.failure(Reason::Syntax))?;
                        for side in sides {
                            left = self.binary(Operator::Multiply, left, side)?
                        }
                        left = self.binary(Operator::Multiply, left, rhs)?;
                        continue;
                    }
                }
                if action == Action::Skip && w.alt.has(|r| matches!(r, TargetList)) {
                    return Err(error(Reason::Syntax, w.token.span));
                }
                let first = left.span();
                left = self.apply(action, left, rhs).map_err(|mut e| {
                    if e.reason == Reason::IncompatibleUnits
                        && first.start == 1
                        && self.words.first().is_some_and(|w| w.token.text == "(")
                    {
                        e.span.start = 0
                    }
                    e
                })?;
                continue;
            }
            if self.has(|p| matches!(p, Production::Target | RangeMiddle | RangeEnd)) {
                if min > CONVERSION {
                    break;
                }
                self.step();
                if w.alt.multiple && w.alt.has(|r| matches!(r, Production::Target)) {
                    if matches!(left.node.kind, Expr::Convert(..)) {
                        return Err(error(Reason::Syntax, w.token.span));
                    }
                    self.penalty = self
                        .penalty
                        .saturating_sub(4500)
                        .saturating_add(w.token.span.start.min(100) as i32);
                } else {
                    self.penalty = self.penalty.saturating_sub(500)
                }
                left = self.target(left, true)?;
                self.end_of_conversion()?;
                continue;
            }
            if min <= JOIN && matches!(left.kind(), Kind::Date | Kind::Time) && self.starts_value()
            {
                let span = self.span();
                let next = self.adjacent_value(POWER)?;
                left = self
                    .combine_moment(left, next)
                    .map_err(|_| error(Reason::MissingOperator, span))?;
                continue;
            }
            if min <= PRODUCT
                && !left.plain()
                && w.token.value().is_some()
                && let Some(unit) = self
                    .get(1)
                    .and_then(|n| n.alt.unit)
                    .and_then(|i| self.parser.data.spellings.get(i))
                && !unit.written_after
                && unit.reading.factors.iter().all(|(_, n)| *n < 0)
                && let Some(number) = self.read_number()?
            {
                let units = self.spelled(unit, self.span(), -1);
                self.step();
                let duration = self.attach(number, units, unit.part, &unit.reading.count)?;
                left = self.binary(Operator::Divide, left, duration)?;
                continue;
            }
            if min <= NEIGHBOUR
                && (self.starts_value()
                    || self.unit().is_some_and(|u| u.written_before)
                        && self.get(1).is_some_and(|w| w.token.value().is_some()))
                && !left.grouped
                && self.default(|p| matches!(p, Adjacent(..)))
            {
                let saved = self.at;
                let rhs = self.adjacent_value(JOIN)?;
                if rhs.discount.is_some()
                    || rhs.kind() == Kind::Percent
                        && self.has(|p| matches!(p, OptionalDecrease))
                        && self.next_target()
                {
                    // An adjacent discount binds more tightly than a
                    // postposed relation. It can follow only after the
                    // ratio becomes the numerator of a new amount.
                    if suffix_end == Some(saved) {
                        let mark = self
                            .words
                            .get(saved.saturating_add(1))
                            .filter(|w| w.alt.has(|p| matches!(p, Percentage)));
                        if in_numerator && left.plain() {
                            self.at = saved;
                            break;
                        }
                        return Err(error(
                            Reason::Syntax,
                            mark.map_or(rhs.span(), |w| w.token.span),
                        ));
                    }
                    // A following discount adjusts a function's result.
                    if min == UNARY
                        && start
                            .checked_sub(1)
                            .and_then(|i| self.words.get(i))
                            .is_some_and(|w| {
                                w.alt.uses.iter().any(|s| matches!(s, Sense::Function(_)))
                            })
                    {
                        self.at = saved;
                        break;
                    }
                    if rhs.discount.is_none() {
                        self.step()
                    }
                    left = self.reduction(left, rhs)?;
                    continue;
                }
                if rhs.reversed {
                    left = self.binary(Operator::Multiply, rhs, left)?;
                    continue;
                }
                let facts = self.facts(&left, &rhs);
                let post = self.word().and_then(|w| {
                    w.alt.roles().find_map(|(p, _)| {
                        if let SuffixRelation(level, f) = p {
                            Some((level, f))
                        } else {
                            None
                        }
                    })
                });
                // A case ending followed by a relative marker belongs
                // to the duration. It cannot also price a preceding sum.
                if post.is_some()
                    && self.has(|p| matches!(p, RangeStartSuffix))
                    && self
                        .get(1)
                        .is_some_and(|w| w.alt.has(|p| matches!(p, RelativeSuffix(_))))
                    && self
                        .words
                        .get(saved)
                        .is_some_and(|w| w.alt.number_word().is_some())
                    && facts.right_duration
                {
                    self.at = saved;
                    return Err(self.failure(Reason::MissingOperator));
                }
                if post.is_some_and(|(level, _)| {
                    min > level && !(in_numerator && level == PRODUCT && facts.same)
                }) {
                    // A suffix applies at the same level as the corresponding infix.
                    self.at = saved;
                    break;
                }
                if facts.descending
                    && (self.words.get(saved).is_some_and(|n| n.alt.unit.is_some())
                        || matches!(left.node.kind, Expr::Binary(Operator::Add, ..)))
                {
                    self.penalty = self.penalty.saturating_sub(100);
                }
                let action = if let Some((_, f)) = post {
                    let makes_total = self.has(|r| matches!(r, MakesTotal));
                    self.step();
                    suffix_end = Some(self.at);
                    if makes_total && (left.each || rhs.each) {
                        left = self.total_each(left, rhs)?;
                        continue;
                    }
                    f(&facts)
                } else if facts.written_cancels
                    && left
                        .units
                        .iter()
                        .any(|factor| factor.exponent < 0 && factor.span.start == left.span().start)
                {
                    // A leading denominator is itself the marker for a rate.
                    Action::Multiply
                } else if w
                    .alt
                    .uses
                    .iter()
                    .any(|u| matches!(u, Sense::Constant(_) | Sense::Function(_)))
                {
                    Action::Skip
                } else {
                    self.parser
                        .defaults
                        .iter()
                        .find_map(|part| {
                            if let Adjacent(_, f) = part {
                                Some(f(&facts))
                            } else {
                                None
                            }
                        })
                        .unwrap_or(Action::Skip)
                };
                if action == Action::Skip {
                    self.at = saved;
                    break;
                }
                let first = left.span();
                left = self.apply(action, left, rhs).map_err(|mut e| {
                    if e.reason == Reason::IncompatibleUnits
                        && first.start == 1
                        && self.words.first().is_some_and(|w| w.token.text == "(")
                    {
                        e.span.start = 0
                    }
                    e
                })?;
                continue;
            }
            if min <= CONVERSION
                && self.default(|p| matches!(p, AdjacentTarget))
                && self.target_start(false)
            {
                // Only a final target can omit its conversion word.
                // A target marked on the unit itself is explicit.
                let marked = self.has(|r| matches!(r, TargetForm));
                let start = self.span();
                left = self.target(left, false)?;
                if left.moment() && self.has(|p| matches!(p, CurrentMoment)) {
                    self.step();
                }
                if self.token().is_some_and(|t| t.value().is_some()) {
                    return Err(self.failure(Reason::MissingOperator));
                }
                if self.word().is_some() && !(marked && self.is(")")) {
                    return Err(error(Reason::Syntax, start));
                }
                continue;
            }
            break;
        }
        Ok(left)
    }
    // A word operating on a complete sum can use its converted
    // result. Ordinary product signs require explicit grouping.
    fn end_of_conversion(&mut self) -> Result<()> {
        if self.relative_endpoint(0) {
            return Ok(());
        }
        if self.has(|r| matches!(r, WholeSums)) {
            self.penalty = self.penalty.saturating_add(15_000);
            return Ok(());
        }
        if self.is("(")
            || self.has(|r| matches!(r, DecreasePrefix))
            || self.word().is_some_and(|w| {
                w.token.value().is_some()
                    || w.alt.uses.iter().any(|role| {
                        matches!(
                            role,
                            Sense::Number(_) | Sense::Function(_) | Sense::Constant(_)
                        )
                    })
            })
        {
            return Err(self.failure(Reason::MissingOperator));
        }
        if self.get(1).is_none() {
            return Ok(());
        }
        if self.operator().is_some()
            || self.has(|p| matches!(p, Infix(PRODUCT | PHRASE | SUM, ..)))
                && !self.has(|r| matches!(r, Production::Target))
        {
            return Err(self.failure(Reason::Syntax));
        }
        Ok(())
    }
    /// Try the entire following rate before applying an infix to just
    /// its first factor. A trial never starts another trial.
    fn whole_rate(
        &mut self,
        amount: &Value,
        term: &Value,
        start: usize,
        connector: &Alternative,
    ) -> Option<Value> {
        let either_side = connector.has(|p| matches!(p, LeadingRate));
        if self.probing_rate
            || either_side
                && self.has(|p| matches!(p, Lasting))
                && (!term.shape.rate() || !amount.shape.below.is_empty())
            || self.words.len() > 64
            || !(self.is("/") || self.is("*") || self.has(|p| matches!(p, Infix(PRODUCT, ..))))
        {
            return None;
        }
        let mut probe = Self::new(self.parser, self.query, self.words.clone());
        probe.at = start;
        probe.depth = self.depth;
        probe.probing_rate = true;
        // The first denominator may complete a rate. A multiplier or
        // another operation on that rate need not be part of the divisor.
        if self.is("/") {
            let mut inner = 0usize;
            for (offset, word) in self
                .words
                .iter()
                .enumerate()
                .skip(self.at.saturating_add(1))
            {
                match word.token.text.as_str() {
                    "(" => inner = inner.saturating_add(1),
                    ")" if inner == 0 => break,
                    ")" => inner = inner.saturating_sub(1),
                    _ if inner == 0
                        && (word.multiplies()
                            && self
                                .words
                                .get(offset.saturating_add(1))
                                .is_some_and(|w| w.alt.unit.is_none())
                            || word.alt.has(|p| matches!(p, Infix(PRODUCT, ..)))) =>
                    {
                        probe.words.truncate(offset);
                        break;
                    }
                    _ => {}
                }
            }
        }
        probe.alternate_scope.clone_from(&self.alternate_scope);
        let rate = probe.expression(PRODUCT).ok()?;
        if probe.at <= self.at {
            return None;
        }
        if rate.each {
            return None;
        }
        if let Some(requires) = connector.uses.iter().find_map(|sense| match sense {
            Sense::Role(WholeProduct(requires), _) => Some(requires),
            _ => None,
        }) {
            if requires(&self.facts(amount, &rate)) {
                self.at = probe.at;
                return Some(rate);
            }
            return None;
        }
        // Taking a duration before a rate is a fallback. A following
        // product may finish that rate and instead supply a total.
        if !either_side
            && self.has(|p| matches!(p, Lasting | LeadingRate))
            && term.shape.rate()
            && self.facts(amount, term).reverse_cancels
            && !self.facts(amount, term).cancels
            && !rate.shape.rate()
        {
            self.at = probe.at;
            return Some(rate);
        }
        if !connector.has(|p| matches!(p, Lasting | LeadingRate))
            || !matches!(
                rate.node.kind,
                Expr::Binary(Operator::Divide, ..) | Expr::PerUnit(..)
            )
        {
            return None;
        }
        let facts = self.facts(amount, &rate);
        let fits = if either_side {
            facts.numerator || facts.denominator
        } else {
            facts.reverse_cancels && facts.right_written
        };
        if !fits {
            return None;
        }
        let mut rest = rate.shape.below.clone();
        for side in &amount.shape.below {
            if let Some(i) = rest.iter().position(|d| d == side) {
                rest.remove(i);
            }
        }
        if rest.len() > 1 && !facts.reverse_cancels {
            return None;
        }
        if either_side
            && let Expr::Binary(Operator::Divide, _, right) = &rate.node.kind
            && right.folded().is_some()
            && (!rest.is_empty() || rate.shape.hidden.is_some())
        {
            return None;
        }
        // A further divisor that cancels a side of the original
        // amount applies after the rate, not inside it.
        if let Expr::Binary(Operator::Divide, left, right) = &rate.node.kind
            && let Expr::Quantity(_, units) = &left.kind
            && units.iter().any(|u| u.exponent < 0)
            && let Expr::Quantity(_, end) = &right.kind
            && end.iter().filter(|u| u.exponent > 0).any(|u| {
                self.parser
                    .data
                    .units
                    .get(&u.id)
                    .is_some_and(|c| amount.shape.below.contains(&c.dimension))
            })
        {
            return None;
        }
        self.at = probe.at;
        Some(rate)
    }
    fn operator(&self) -> Option<Operator> {
        self.operator_at_offset(0)
    }
    pub(super) fn operator_at_offset(&self, offset: usize) -> Option<Operator> {
        let w = self.get(offset)?;
        match w.token.text.as_str() {
            "+" => Some(Operator::Add),
            "-" => Some(Operator::Subtract),
            "*" => Some(Operator::Multiply),
            "/" => Some(Operator::Divide),
            _ => w.alt.uses.iter().find_map(|s| {
                if let Sense::Operator(o) = s {
                    Some(*o)
                } else {
                    None
                }
            }),
        }
    }
    /// Next to a product sign, a whole written unit can itself
    /// represent one of that unit. A prefix price still takes its number.
    fn single_factor(&mut self) -> Result<Option<Value>> {
        let second = self.at > 1
            && self
                .at
                .checked_sub(1)
                .and_then(|i| self.words.get(i))
                .is_some_and(WordAt::multiplies);
        if (!second && self.at != 0)
            || second
                && self
                    .get(1)
                    .is_some_and(|w| w.alt.has(|p| matches!(p, UnitQuestion)))
            || self.unit_after(0).is_none()
            || self.unit().is_some_and(|u| {
                u.written_before
                    && self
                        .get(1)
                        .is_some_and(|t| t.token.text == "(" || t.alt.number_word().is_some())
            })
        {
            return Ok(None);
        }
        // A fragment of a larger measure cannot form a compound
        // unit by itself. Point at the whole incompatible product.
        if self.at == 0
            && self.unit().is_some_and(|u| u.part)
            && let [first, join, last] = self.words.as_slice()
            && join.multiplies()
            && last.alt.unit.is_some()
        {
            return Err(error(
                Reason::IncompatibleUnits,
                first.token.span.union(last.token.span),
            ));
        }
        let saved = (self.at, self.penalty, self.depth);
        let start = self.span();
        let leading_power = self
            .get(1)
            .is_some_and(|w| matches!(w.token.kind, TokenKind::Exponent(_)) || w.token.text == "^");
        if let Ok(unit) = self.read_units(false, false)
            && (second
                || self.word().is_some_and(|w| w.multiplies())
                || leading_power && self.target_start(false))
        {
            self.penalty = self.penalty.saturating_add(100_000);
            return self
                .attach(
                    Value::number(Fraction::one(), self.from(start)),
                    unit.list,
                    unit.part,
                    &unit.count,
                )
                .map(Some);
        }
        (self.at, self.penalty, self.depth) = saved;
        Ok(None)
    }

    pub fn primary(&mut self) -> Result<Value> {
        let after_divisor = self
            .at
            .checked_sub(1)
            .and_then(|i| self.words.get(i))
            .is_some_and(|w| w.token.text == "/");
        let word = self
            .word()
            .ok_or_else(|| self.failure(Reason::Incomplete))?;
        let span = word.token.span;
        if let Some(value) = self.requested()? {
            return Ok(value);
        }
        if self.operator() == Some(Operator::Subtract)
            && !self.has(|p| matches!(p, DecreasePrefix))
            && (self.at != 0 || !self.has(|p| matches!(p, LeadingRate)))
        {
            self.step();
            return self.expression(UNARY)?.negate(span).map_err(|mut e| {
                e.span = e.span.union(self.previous());
                e
            });
        }
        if self.is("+") {
            if self.as_exponent {
                return Err(self.failure(Reason::Syntax));
            }
            self.step();
            return self.expression(UNARY);
        }
        if self.has(|r| matches!(r, DecreasePrefix)) {
            return self.leading_discount();
        }
        // A source marker followed by two bare units describes conversion
        // of one, distinct from a range with two endpoints.
        if self.has(|r| matches!(r, RangeStart))
            && self.unit_after(1).is_some()
            && self
                .get(2)
                .is_some_and(|w| w.alt.has(|r| matches!(r, Production::Target)))
            && self.unit_after(3).is_some()
        {
            self.step();
            return self.implied_one();
        }
        if let Some(value) = self.day_question()? {
            return self.postfix(value);
        }
        if let Some(value) = self.leading_clock(false)? {
            return self.postfix(value);
        }
        if self.has(|r| matches!(r, RelativePrefix(_) | WeekOffset(_) | WeekdayShift(_)))
            && let Some(value) = self.temporal()?
        {
            return self.postfix(value);
        }
        if self.has(|r| matches!(r, Production::Target))
            && self.get(1).is_some_and(|n| {
                n.alt.has(|p| matches!(p, UnitQuestion))
                    && n.alt.has(|p| matches!(p, Production::Target))
            })
        {
            self.step();
            return self.expression(CONVERSION);
        }
        if self.at == 0 && self.has(|r| matches!(r, LeadingRate)) {
            self.step();
            let rate = self.expression(JOIN)?;
            if rate.each {
                return Err(incompatible(self.from(span)));
            }
            if self.has(|r| matches!(r, Lasting)) {
                return Ok(rate);
            }
            if self.word().is_none() {
                // A leading rate needs a second amount. A name
                // following the number could have started that amount.
                let marker = self.words.last().filter(|end| {
                    end.alt.unit.is_some() || end.alt.has(|p| matches!(p, Percentage))
                });
                return Err(error(Reason::Syntax, marker.map_or(span, |w| w.token.span)));
            }
            let amount = self.expression(JOIN)?;
            let facts = self.facts(&rate, &amount);
            if !facts.left_rate || facts.right_rate || !(facts.cancels || facts.reverse_numerator) {
                return Err(error(Reason::Syntax, span));
            }
            let apply = word
                .alt
                .roles()
                .find_map(|(p, _)| {
                    if let Infix(_, _, apply) = p {
                        Some(apply)
                    } else {
                        None
                    }
                })
                .ok_or_else(|| incompatible(span))?;
            return self.apply(apply(&facts), rate, amount);
        }
        if self.has(|r| matches!(r, LeadingPercentage)) {
            self.step();
            // A percentage takes a number. A following unit may convert
            // the price adjusted by this percentage.
            let old = self.as_exponent;
            self.as_exponent = true;
            let mut value = self.expression(POWER)?;
            self.as_exponent = old;
            value.shape.kind = Kind::Percent;
            let whole = self.from(span);
            value = value.wrap(Expr::Percent, whole)?;
            if self.has(|r| matches!(r, DecreaseSuffix)) {
                self.step();
                value.discount = Some(self.previous());
            }
            return Ok(value);
        }
        if self
            .at
            .checked_sub(1)
            .and_then(|i| self.words.get(i))
            .is_some_and(|n| n.alt.has(|p| matches!(p, Lasting)) && !n.alt.multiple)
            && self.unit_after(0).is_some()
            && self
                .get(1)
                .is_some_and(|w| w.token.text == "/" || w.alt.has(|p| matches!(p, JoinUnits)))
        {
            return self.implied_rate();
        }
        if let Some(value) = self.single_factor()? {
            return Ok(value);
        }
        if let Some(value) = self.question()? {
            return Ok(value);
        }
        if let Some(value) = self.temporal()? {
            return self.postfix(value);
        }
        let mut grouped = false;
        let mut prefix = None;
        let mut value = if self.take("(") {
            self.grouped = self.grouped.saturating_add(1);
            let old = self.as_exponent;
            self.as_exponent = false;
            let mut v = self.expression(CONVERSION)?;
            self.as_exponent = old;
            self.grouped = self.grouped.saturating_sub(1);
            if !self.take(")") {
                return Err(self.expected_closer());
            }
            grouped = true;
            v.grouped = true;
            v
        } else if let Some(v) = self.read_number()? {
            v
        } else if let Some(v) = self.named_value()? {
            v
        } else if self.has(|r| matches!(r, ImpliedOne)) {
            if after_divisor {
                return Err(self.failure(Reason::Syntax));
            }
            self.step();
            if !self.unit_start() {
                return Err(error(Reason::Syntax, span));
            }
            Value::number(Fraction::one(), span)
        } else if let Some(s) = self.unit() {
            let before = s.written_before
                && self.get(1).is_some_and(|w| {
                    w.token.value().is_some()
                        || w.token.text == "("
                        || w.token.text == "-" && self.get(2).is_some_and(|n| !n.space)
                        || w.alt.number_word().is_some()
                        || matches!(w.token.kind, TokenKind::Fraction(..))
                        || w.alt.uses.iter().any(|s| matches!(s, Sense::Function(_)))
                });
            if before {
                self.step();
                prefix = Some(s);
                // The tokenizer reserves the dots of a date even after
                // a prefix. Diagnose malformed fields before accepting
                // the first one as the entire amount.
                if self.get(1).is_some_and(|w| w.token.text == ".") {
                    let saved = self.at;
                    self.numeric_date()?;
                    self.at = saved;
                }
                if let Some(n) = self.read_number()? {
                    n
                } else {
                    // Like a power, the operand of a prefix is complete before a
                    // following unit. That unit can be the conversion target.
                    let old = self.as_exponent;
                    self.as_exponent = true;
                    let operand = self.expression(POWER)?;
                    self.as_exponent = old;
                    operand
                }
            } else if !s.reading.count.is_one()
                || self.at == 0 && s.singular.is_some()
                || self.at == 0
                    && self.default(|r| matches!(r, AdjacentTarget))
                    && self.get(1).is_some_and(|next| {
                        next.alt.unit.is_some()
                            || next.alt.has(|p| {
                                matches!(
                                    p,
                                    Production::Target
                                        | TargetList
                                        | PartSuffix
                                        | UnitFirst
                                        | RangeEnd
                                        | RangeStart
                                        | RelativeSuffix(_)
                                )
                            })
                            || next.token.text == "→"
                            || (next.token.text == "/" || next.alt.has(|p| matches!(p, JoinUnits)))
                                && (!next.alt.has(|p| matches!(p, ImpliedOne))
                                    || self.get(3).is_some())
                                && self.unit_after(2).is_some()
                    })
            {
                Value::number(Fraction::one(), span)
            } else {
                return Err(self.failure(Reason::Syntax));
            }
        } else if word.alt.zone.is_some() {
            return Err(self.failure(Reason::UnknownWord));
        } else {
            return Err(self.failure(Reason::Syntax));
        };
        let mut implicit = !grouped
            && prefix.is_none()
            && (matches!(
                word.token.kind,
                TokenKind::Fraction(..) | TokenKind::Number(_)
            ) || matches!(value.node.kind, Expr::Number(..) | Expr::Constant(_))
                || matches!(value.node.kind, Expr::Call(..))
                    && (!word.token.text.chars().any(char::is_alphanumeric)
                        || matches!(
                            value.node.kind,
                            Expr::Call(unitcast_number::Function::SquareRoot, ..)
                        )));
        if grouped && self.is("!") {
            value = self.factorial(value, span)?;
        }
        value = self.postfix(value)?;
        if self.as_exponent {
            return Ok(value);
        }
        implicit &= !matches!(
            value.node.kind,
            Expr::Binary(Operator::Power, ..) | Expr::Factorial(..)
        );
        while implicit
            && !(self.list_argument && self.alternate_scope.contains(&self.at))
            && self.word().is_some_and(|w| {
                w.alt.uses.iter().any(|s| {
                    matches!(s,Sense::Function(f) if !f.after) || matches!(s, Sense::Constant(_))
                })
            })
        {
            let Some(next) = self.named_value()? else {
                break;
            };
            implicit = !matches!(next.node.kind, Expr::Call(..));
            let right = self.postfix(next)?;
            value = self.binary(Operator::Multiply, value, right)?;
        }
        if let Some(s) = prefix {
            let mut units = self.spelled(s, span, 1);
            if self
                .unit()
                .is_some_and(|u| u.reading == s.reading && u.written_after)
                // A repeated name can clarify a prefix. With a power it
                // denotes a different unit, possibly the target.
                && !self.get(1).is_some_and(|w| {
                    w.token.value().is_some()
                        || w.token.text == "^"
                        || w.token.text == "*" && self.unit_after(2).is_some()
                        || matches!(w.token.kind, TokenKind::Exponent(_))
                        || w.alt.uses.iter().any(|s| matches!(s, Sense::Suffix(_)))
                })
            {
                if self.word().is_some_and(|w| !w.space) && self.parser.shape(&units).point {
                    // A suffix joined to the number normally repeats
                    // the scale named by its prefix.
                    // When the same suffix surrounds the destination
                    // scale, it belongs to that scale instead.
                    let surrounds = self.unit_after(1).is_some_and(|to| to.reading != s.reading)
                        && self.token().is_some_and(|current| {
                            [2, 3]
                                .into_iter()
                                .any(|n| self.get(n).is_some_and(|w| w.token.text == current.text))
                        });
                    if !surrounds {
                        self.penalty = self.penalty.saturating_sub(3000);
                    }
                }
                self.step();
            }
            let mut count = s.reading.count.clone();
            if self.is("*") && self.unit_after(1).is_some() {
                self.step();
                let following = self.read_units(false, false)?;
                units.extend(following.list);
                count = std::ops::Mul::mul(count, following.count);
            } else if units.iter().all(|u| u.exponent < 0) && self.unit_start() {
                let mut following = self.read_units(false, false)?;
                count = std::ops::Mul::mul(count, following.count);
                following.list.extend(units);
                units = following.list;
            }
            value = self.attach(value, units, s.part, &count)?;
            value.shifted_prefix = value.shifted
                && self
                    .words
                    .iter()
                    .find(|w| w.token.span.start > span.start)
                    .is_some_and(|w| {
                        w.token
                            .text
                            .split_once('.')
                            .is_none_or(|(_, digits)| digits.len() == 2)
                    });
            if (self.is("/") || self.has(|r| matches!(r, JoinUnits)))
                && self.unit_after(1).is_some()
            {
                self.step();
                let list = self.read_units(false, true)?.list;
                value = self.per_unit(value, list)?;
            }
        }
        if self.has(|r| matches!(r, ImpliedOne)) && value.part() {
            self.step()
        }
        if value.plain()
            && let Some(unit) = self.unit()
            && !unit.written_after
            && unit.reading.factors.iter().all(|(_, n)| *n < 0)
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|p| matches!(p, UnitQuestion)))
        {
            // A full rate name may already include its own count.
            // A preceding number is then the numerator, not a count
            // of the named unit.
            let counted = value.span().end <= self.span().start
                && unit.text.split_whitespace().next().is_some_and(|first| {
                    self.parser
                        .words
                        .get(&folded_key(first))
                        .is_some_and(|entries| {
                            entries
                                .iter()
                                .any(|w| matches!(&w.sense, Sense::Number(n) if n.value.is_one()))
                        })
                });
            // Prefer the ordinary suffix if the same spelling would
            // otherwise give a prefix that identical meaning.
            if !counted
                && let [(id, -1)] = unit.reading.factors.as_slice()
                && self.parser.entries(&folded_key(&unit.text)).any(|(_, other)| {
                    other.written_after && unit.reading.count == other.reading.count
                        && matches!(other.reading.factors.as_slice(), [(candidate, 1)] if candidate == id)
                })
            {
                return Err(self.failure(Reason::Syntax));
            }
            let factors = self.spelled(unit, self.span(), if counted { 1 } else { -1 });
            self.step();
            value = self.attach(value, factors, unit.part, &unit.reading.count)?;
        }
        if (value.plain()
            || value.kind() == Kind::Angle
                && !(self.get(1).is_some_and(|w| w.token.text == "+")
                    && self.unit_after(2).is_some())
                && (self.depth == 1
                    || self.unit().is_none_or(|u| {
                        self.parser.shape(&self.spelled(u, span, 1)).dim.is_none()
                    })))
            && (self.unit_start()
                || self.unit().is_some()
                    && self.has(|r| matches!(r, TargetForm))
                    && (self.at == 1
                        || value.span().start == 0
                        || !value.part()
                            && !self.words.iter().take(self.at).any(|w| {
                                matches!(w.token.text.as_str(), ":" | "-")
                                    || w.alt.has(|p| matches!(p, RangeMiddle | ClockPrefix))
                            })))
            && !self.as_exponent
            && self.group_target != Some(self.at)
            && !self.after_fraction(&value)
        {
            let mut entry = self.read_units(false, false)?;
            if self.has(|p| matches!(p, UnitQuestion)) && entry.list.iter().all(|f| f.exponent < 0)
            {
                for f in &mut entry.list {
                    f.exponent = f.exponent.saturating_neg();
                }
            }
            value = self.attach(value, entry.list, entry.part, &entry.count)?;
        }
        if value.plain()
            && self.is("/")
            && (!after_divisor || self.word().is_some_and(|w| !w.space))
            && self.unit_after(1).is_some_and(|u| u.reading.count.is_one())
            && !self.as_exponent
        {
            self.step();
            let units = self.read_units(false, true)?;
            // A unit beginning with a slash can still have factors
            // above the line when the numeral introduces it.
            value = self.attach(value, units.list, units.part, &units.count)?;
        }
        if self.has(|r| matches!(r, Epoch)) && value.plain() {
            self.step();
            value.shape.kind = Kind::Moment;
            value = value.wrap(Expr::Timestamp, self.from(span))?
        }
        self.percentage(value)
    }
    fn factorial(&mut self, value: Value, start: Span) -> Result<Value> {
        let mut n = 0u32;
        while self.take("!") {
            n = n.saturating_add(1)
        }
        let span = self.from(start);
        if !value.plain() {
            return Err(incompatible(span));
        }
        value.wrap(|v| Expr::Factorial(v, n), span)
    }

    fn postfix(&mut self, mut value: Value) -> Result<Value> {
        loop {
            let span = value.span();
            if self.is("!") {
                value = self.factorial(value, span)?;
            } else if self.is("^") || self.operator() == Some(Operator::Power) {
                self.step();
                let old = self.as_exponent;
                self.as_exponent = true;
                let right = self.expression(POWER)?;
                self.as_exponent = old;
                value = self
                    .binary(Operator::Power, value, right)
                    .map_err(|mut e| {
                        e.span = e.span.union(self.previous());
                        e
                    })?;
            } else if let Some(exponent) = self.exponent()
                && !(self
                    .word()
                    .is_some_and(|w| w.alt.uses.iter().any(|s| matches!(s, Sense::Prefix(_))))
                    && self.get(1).is_some_and(|w| w.alt.unit.is_some()))
            {
                let power = Value::number(integer(i64::from(exponent)), self.span());
                self.step();
                value = self.binary(Operator::Power, value, power)?;
            } else if let Some(function) = self.word().and_then(|w| {
                w.alt.uses.iter().find_map(|s| {
                    if let Sense::Function(f) = s
                        && f.after
                    {
                        Some(f.function)
                    } else {
                        None
                    }
                })
            }) {
                let name = self.span();
                self.step();
                value = self.call(function, vec![value], span.union(name), name)?;
            } else {
                break;
            }
        }
        Ok(value)
    }
    pub fn exponent(&self) -> Option<i32> {
        let w = self.word()?;
        if let TokenKind::Exponent(n) = w.token.kind {
            return Some(n);
        }
        w.alt.uses.iter().find_map(|s| {
            if let Sense::Suffix(n) = s {
                Some(*n)
            } else {
                None
            }
        })
    }
    pub fn small_integer(&self) -> Option<i32> {
        self.token()?.value()?.to_integer().to_i32()
    }
    fn named_value(&mut self) -> Result<Option<Value>> {
        let Some(w) = self.word() else {
            return Ok(None);
        };
        let span = w.token.span;
        if let Some(Sense::Numeral(n)) = w.alt.uses.first() {
            let value = integer(i64::from(*n));
            self.step();
            return Ok(Some(Value::number(value, span)));
        }
        if let Some(c) = w.alt.uses.iter().find_map(|s| {
            if let Sense::Constant(c) = s {
                Some(*c)
            } else {
                None
            }
        }) {
            self.step();
            return Ok(Some(Value::new(Expr::Constant(c), span, Shape::default())));
        }
        let Some(f) = w.alt.uses.iter().find_map(|s| {
            if let Sense::Function(f) = s
                && !f.after
            {
                Some(f)
            } else {
                None
            }
        }) else {
            return Ok(None);
        };
        self.step();
        if self.has(|p| matches!(p, Production::Target))
            && self.get(1).is_some_and(|n| n.token.value().is_some())
            && self.has(|p| matches!(p, RangeEnd))
        {
            self.step();
        }
        let mut args = Vec::new();
        let mut index = None;
        if f.indexed
            && let Some(next) = self.word()
            && let Some(n) = next.token.value()
            && (!next.space || matches!(next.token.kind, TokenKind::Index(_)))
        {
            index = Some(Value::number(n.clone(), next.token.span));
            self.step()
        }
        if self.take("(") {
            loop {
                args.push(self.expression(CONVERSION)?);
                if self.take(")") {
                    break;
                }
                if !self.take(",") && !self.take(";") {
                    return Err(self.expected_closer());
                }
            }
        } else if f.function.arity().is_none() {
            loop {
                let start = self.at;
                let separated = !args.is_empty() && (self.take(",") || self.take(";"));
                if !separated
                    && !args.is_empty()
                    && matches!(self.operator(), Some(Operator::Add | Operator::Subtract))
                {
                    break;
                }
                if !args.is_empty() && self.has(|p| matches!(p, TargetList)) {
                    self.step()
                }
                if self.word().is_none()
                    || !separated
                        && !args.is_empty()
                        && self.word().is_some_and(|w| {
                            matches!(w.token.kind, TokenKind::Sign) && w.token.text != "("
                                || w.alt.has(|p| matches!(p, Production::Target))
                        })
                {
                    self.at = start;
                    break;
                }
                let before = self.at;
                let saved = std::mem::replace(&mut self.list_argument, true);
                let arg = self.expression(UNARY);
                self.list_argument = saved;
                match arg {
                    Ok(value) if self.at > before => args.push(value),
                    Err(e) if e.reason == Reason::TooComplex => return Err(e),
                    _ => {
                        self.at = start;
                        break;
                    }
                }
            }
            if args.len() < 2 {
                return Err(error(Reason::Syntax, span));
            }
        } else {
            if !unary(f.function) && index.is_none() && f.last_argument.is_none() {
                return Err(error(Reason::Syntax, span));
            }
            if !f.phrase.chars().any(char::is_alphanumeric)
                && self.word().is_some_and(|w| {
                    w.token.value().is_some()
                        || w.alt
                            .uses
                            .iter()
                            .any(|s| matches!(s, Sense::Constant(_) | Sense::Function(_)))
                })
            {
                let old = self.as_exponent;
                self.as_exponent = true;
                args.push(self.expression(POWER)?);
                self.as_exponent = old
            } else {
                args.push(self.expression(UNARY)?)
            }
        }
        if let Some(last) = index {
            args.push(last)
        } else if let Some(n) = &f.last_argument
            && (!f.indexed || args.len() == 1)
        {
            args.push(Value::number(n.clone(), span))
        }
        self.call(f.function, args, self.from(span), span).map(Some)
    }
}
fn unary(function: Function) -> bool {
    use Function::*;
    !matches!(
        function,
        Average
            | Median
            | Sum
            | Minimum
            | Maximum
            | StandardDeviation
            | Variance
            | Hypotenuse
            | Modulo
            | Power
            | AnyRoot
            | Logarithm
            | GreatestCommonDivisor
            | LeastCommonMultiple
            | Combinations
            | Permutations
    )
}
