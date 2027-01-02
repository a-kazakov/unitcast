//! Precedence climbing over a single set of lexical readings.

use crate::weights;
use crate::{algebra::*, lexicon::Sense, search::Result, words::Alternative, *};
use Production::*;
use unitcast_number::{One, ToPrimitive, integer};

#[derive(Clone, Copy)]
pub(crate) struct WordAt<'a> {
    pub token: &'a Token,
    pub alt: &'a Alternative,
    pub space: bool,
    pub skipped_word: bool,
}
impl WordAt<'_> {
    pub(super) fn numeric(&self) -> bool {
        self.token.value().is_some() || self.alt.number_word().is_some()
    }
    pub(super) fn multiplies(&self) -> bool {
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
    pub attachment: Attachment,
    pub alternate_suffixes: usize,
    pub literal_units: std::collections::BTreeSet<Span>,
    pub depth: u8,
    pub grouped: usize,
    pub as_exponent: bool,
    pub range_start: bool,
    pub elapsed: bool,
    pub relative_amount: bool,
    probing_rate: bool,
    pub alternate_scope: Option<usize>,
    pub(super) group_target: Option<usize>,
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
            attachment: Attachment::default(),
            alternate_suffixes: 0,
            literal_units: Default::default(),
            depth: 0,
            grouped: 0,
            as_exponent: false,
            range_start: false,
            elapsed: false,
            relative_amount: false,
            probing_rate: false,
            alternate_scope: None,
            group_target: None,
            list_argument: false,
        }
    }
    pub(super) fn retry(&self) -> Result<Self> {
        self.query.check_cancelled()?;
        Ok(Self::new(self.parser, self.query, self.words.clone()))
    }
    // A probe reads only part of the sentence. Keep the spelling
    // priorities from both parts when accepting its continuation.
    pub(super) fn accept_probe(&mut self, probe: &Self) {
        self.at = probe.at;
        self.alternate_suffixes = self
            .alternate_suffixes
            .saturating_add(probe.alternate_suffixes);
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
        self.has_at(0, accept)
    }
    pub fn has_at(&self, n: usize, accept: impl Fn(Production) -> bool) -> bool {
        self.get(n).is_some_and(|w| w.alt.has(accept))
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
    pub(super) fn skip_role(&mut self, accepts: impl Fn(Production) -> bool) {
        if self.has(accepts) {
            self.step();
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
    pub fn finish(&mut self) -> Result<(Node, i32, bool, bool)> {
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
            let mut other = self.retry()?;
            other.elapsed = true;
            if let Ok(result) = other.read_sentence() {
                self.literal_units = other.literal_units;
                self.alternate_suffixes = other.alternate_suffixes;
                self.attachment = other.attachment;
                return Ok(result);
            }
        }
        // When ordinary precedence fails, let one relation take a
        // complete sum or read an implicit factor as a list argument.
        // Bound retries independently of the input size.
        for (index, _) in self
            .words
            .iter()
            .enumerate()
            .filter(|(_, w)| {
                w.alt
                    .has(|p| matches!(p, WholeSums | ChangePercent | AskShare))
                    || w.alt.uses.iter().any(|s| matches!(s, Sense::Constant(_)))
            })
            .take(4)
        {
            let mut other = self.retry()?;
            other.alternate_scope = Some(index);
            if let Ok(result) = other.read_sentence() {
                self.literal_units = other.literal_units;
                self.alternate_suffixes = other.alternate_suffixes;
                self.attachment = other.attachment;
                return Ok(result);
            }
        }
        // A suffix can complete a smaller part, or measure an
        // entire expression rather than the final function argument.
        if self.default(|p| matches!(p, AdjacentTarget))
            && let Some(end) = self.words.windows(2).rposition(|pair| {
                matches!(pair, [last, unit] if unit.alt.unit.is_some()
                && (last.token.text == ")" || last.alt.has(|r| matches!(r, PartSuffix))
                    || last.token.value().is_some()
                        && (self.converts(unit.token) || self.words.iter().any(|word| {
                            word.alt.uses.iter().any(|s| matches!(s, Sense::Function(_)))
                        }))))
            })
        {
            let mut other = self.retry()?;
            other.group_target = Some(end.saturating_add(1));
            if let Ok(result) = other.read_sentence()
                && matches!(
                    result.0.kind,
                    Expr::Convert(_, crate::Target::Unit(_) | crate::Target::Units(_), _)
                )
            {
                self.literal_units = other.literal_units;
                self.alternate_suffixes = other.alternate_suffixes;
                self.attachment = other.attachment;
                return Ok(result);
            }
        }
        first
    }
    // A final variadic name binds the complete list. Keep the name outside
    // the last expression so it does not attach to just the last argument.
    fn sentence_value(&mut self) -> Result<Value> {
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

    fn read_sentence(&mut self) -> Result<(Node, i32, bool, bool)> {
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
        if matches!(value.node.kind, Expr::SourceZone(..)) {
            value = self.instant(value)?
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
            .saturating_add((count as f64 * crate::weights::DIMENSION_COST) as i32);
        Ok((
            *value.node,
            self.penalty,
            self.parser.dimensions.contains(&value.shape.dim),
            value.reciprocal,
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
        self.has_role(token, |p| matches!(p, TargetForm))
    }
    fn fraction_bar(&self) -> bool {
        self.is("/")
            && self.word().is_some_and(|w| !w.space)
            && self
                .words
                .get(self.at.saturating_sub(1))
                .is_some_and(|w| w.token.value().is_some())
            && self
                .get(1)
                .is_some_and(|w| !w.space && w.token.value().is_some())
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
    // A nested range can put four parser frames on the stack per
    // level. Leave room for the caller on small worker stacks.
    pub(crate) const MAX_DEPTH: u8 = 32;

    pub fn expression(&mut self, min: u8) -> Result<Value> {
        self.query.check_cancelled()?;
        // A call may recurse through a list, a sign and another call.
        // Keep the entire chain within the same budget as grouped units.
        if self.depth >= Self::MAX_DEPTH {
            return Err(self.failure(Reason::TooComplex));
        }
        self.depth = self.depth.saturating_add(1);
        let value = self.read_expression(min);
        self.depth = self.depth.saturating_sub(1);
        value
    }
    fn read_expression(&mut self, min: u8) -> Result<Value> {
        let start = self.at;
        let left = self.primary(min)?;
        self.continue_expression(start, left, min, false)
    }
    fn continue_expression(
        &mut self,
        start: usize,
        mut left: Value,
        min: u8,
        divisor: bool,
    ) -> Result<Value> {
        let mut pending_sides = Vec::new();
        let mut suffix_end = None;
        // A leading divisor can take a ratio as its numerator.
        let in_numerator = min == PHRASE
            && start
                .checked_sub(1)
                .and_then(|i| self.words.get(i))
                .is_some_and(|word| word.alt.has(|p| matches!(p, UnitFirst)));
        let first = self.at;
        while let Some(w) = self.word() {
            self.query.check_cancelled()?;
            // A further product or quotient applies to the completed rate.
            // Leave adjacent digits together in a written fraction.
            if divisor
                && self.at != first
                && (self.operator() == Some(Operator::Divide) && !self.fraction_bar()
                    || w.multiplies() && self.unit_after(1).is_none()
                    || w.alt.has(|p| p.infix_level() == Some(PRODUCT)))
            {
                break;
            }
            if self.list_argument && min == UNARY && w.alt.has(|p| matches!(p, TargetList)) {
                break;
            }
            if min <= JOIN
                && !left.each
                && w.alt.has(|p| matches!(p, AmountEach))
                && self.get(1).is_none_or(|next| {
                    next.token.text == ")"
                        || matches!(next.token.text.as_str(), "+" | "-" | "*" | "/")
                        || next.alt.has(|p| {
                            matches!(
                                p,
                                JoinUnits | Infix(..) | Production::Target | Postposed(..)
                            )
                        })
                })
            {
                self.step();
                // The marker describes the preceding operand. It cannot
                // skip a bare count and attach to a larger expression.
                if left.kind() != Kind::Quantity {
                    return Err(self.failure(Reason::Syntax));
                }
                left.each = true;
                continue;
            }
            if self.time_question(&left) {
                self.step();
                continue;
            }
            if min <= JOIN && left.kind() == Kind::Date && self.place_before_clock(0) {
                let time = self.source_clock()?;
                left = self.combine_moment(left, time)?;
                continue;
            }
            if left.bare_clock()
                && let (Some(zone), end) = self.clock_zone(false)?
            {
                let span = left.span().union(end);
                left = left.local(Some(zone), span)?;
                continue;
            }
            if self.zone_operation(&left) {
                if min > JOIN
                    || min > SUM && !self.has(|p| matches!(p, AtZone))
                    || min > CONVERSION && !left.moment()
                {
                    break;
                }
                left = self.at_zone(left)?;
                continue;
            }
            if min <= NEIGHBOUR && self.starts_temporal_relation(&left) {
                left = self.temporal_relation(left)?;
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
                    if err.reason == Reason::InvalidNumber && err.span.start == w.token.span.start {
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
                && !(w.alt.has(|p| matches!(p, Production::Target))
                    && self.get(1).is_some_and(|n| n.alt.unit.is_some())
                    && !self.next_target())
            {
                if !w
                    .alt
                    .has(|r| matches!(r.infix_level(), Some(CONVERSION | PRODUCT)))
                    || !self.get(1).is_some_and(|n| n.numeric())
                {
                    return Err(self.failure(Reason::Syntax));
                }
                // A conversion before a new quantity is secondary to a
                // rate whose denominator the new quantity cancels.
                self.penalty = self.penalty.saturating_add(weights::CONTINUED_CONVERSION);
            }
            if min <= PHRASE && w.alt.multiple && w.alt.has(|p| matches!(p, UnitFirst)) {
                self.penalty = self.penalty.saturating_sub(weights::UNIT_FIRST);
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
                && self.has(|p| matches!(p.infix_level(), Some(CONVERSION | PRODUCT | SUM)))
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
                        self.penalty = self.penalty.saturating_sub(weights::RANGE_SUFFIX);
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
            if min <= PHRASE
                && self.has(|p| matches!(p, DecreasePrefix))
                && !(left.part() && self.has(|p| matches!(p, OptionalDecrease)))
            {
                let part = self.leading_discount()?;
                left = self.reduction(left, part)?;
                continue;
            }
            if min <= PHRASE
                && left.kind() == Kind::Percent
                && self.has(|p| matches!(p, OptionalDecrease))
                && (self.get(1).is_none_or(|t| t.token.text == ")")
                    || (self.unit_after(1).is_some()
                        && self.get(2).is_none_or(|t| t.token.text == ")")))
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
            if self.is(",") && left.kind() == Kind::Date && self.clock_at(1).is_some() {
                self.step();
                continue;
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
                // A partitive suffix completes its preceding measurement.
                if w.alt.has(|p| matches!(p, PartSuffix)) {
                    self.penalty = self.penalty.saturating_sub(weights::SHARED_CONJUNCTION);
                }
                left = self.suffix_time(left)?;
                continue;
            }
            if min <= PHRASE
                && !left.moment()
                && w.alt.has(|p| matches!(p, Postposed(..) | RangeStartSuffix))
                && self.get(1).is_some_and(|v| v.numeric())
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
            if self.share_conversion() {
                if min > CONVERSION {
                    break;
                }
                self.at = self.at.saturating_add(3);
                let whole = self.expression(SUM)?;
                left = self.apply(Action::Share, left, whole)?;
                continue;
            }
            if min <= CONVERSION
                && self.is_interval(&left)
                && (left.moment() || self.operator().is_none())
            {
                let paired = self.has(|r| matches!(r, PairedRange));
                let end = self.has(|r| matches!(r, RangeEnd));
                let mark = self.span();
                self.range_separator(&mut left)?;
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
                if w.alt.multiple {
                    if matches!(left.node.kind, Expr::Convert(..)) {
                        return Err(error(Reason::Syntax, w.token.span));
                    }
                    self.penalty = self
                        .penalty
                        .saturating_sub(weights::COMPETING_TARGET)
                        .saturating_add(
                            w.token.span.start.min(weights::TARGET_POSITION_LIMIT) as i32
                        );
                } else {
                    self.penalty = self.penalty.saturating_sub(weights::EXPLICIT_TARGET)
                }
                left = self.target(left, true)?;
                self.end_of_conversion()?;
                continue;
            }
            if let Some(operator) = self.operator()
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
                if operator == Operator::Multiply
                    && (left.article.is_some() || rhs.article.is_some())
                {
                    self.score_articles(&left, &rhs, Action::Multiply);
                }
                let result = self.binary(operator, left, rhs);
                left = result.map_err(|mut e| {
                    if e.reason == Reason::IncompatibleUnits {
                        e.span = span
                    }
                    e
                })?;
                continue;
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
                    self.penalty = self.penalty.saturating_add(weights::ATTACHED_UNIT_JOIN);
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
            if let Some(row) = w.alt.relation(Position::Between) {
                let (level, right) = if self.alternate_scope == Some(self.at) {
                    (CONVERSION, SUM)
                } else {
                    (row.level, row.right_level())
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
                // Between bare units a shared connector joins the units.
                // A written denominator also admits an implied multiplier.
                let implicit = w.alt.has(|r| matches!(r, Lasting))
                    && self.unit().is_some()
                    && (left.shape.rate() || !self.divides(w.token))
                    && !self.converts(w.token);
                let compound = self
                    .get(1)
                    .is_some_and(|n| n.token.text == "/" || n.alt.has(|p| matches!(p, JoinUnits)));
                let bare_amount = implicit
                    && (compound
                        || self.get(1).is_none_or(|n| {
                            n.token.text == ")"
                                || n.alt.has(|p| matches!(p, Production::Target))
                                || n.space
                                    && self.default(|r| matches!(r, AdjacentTarget))
                                    && self.unit_after(1).is_some()
                        }));
                if bare_amount && w.alt.multiple {
                    self.penalty = self.penalty.saturating_add(weights::IMPLIED_COUNT);
                }
                if left.kind() == Kind::Percent && w.alt.multiple && level == PHRASE {
                    self.penalty = self.penalty.saturating_sub(weights::PERCENT_PHRASE);
                }
                let right_start = self.at;
                let mut rhs = if bare_amount && compound {
                    self.implied_rate()?
                } else if bare_side || bare_amount {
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
                if left.each || rhs.each {
                    if !w.alt.has(|r| matches!(r, MakesTotal)) {
                        return Err(error(Reason::Syntax, w.token.span));
                    }
                    left = self.total_each(left, rhs)?;
                    continue;
                }
                if level == PRODUCT
                    && w.alt.has(|r| matches!(r, WholeSums))
                    && let Some(rate) = self.complete_rate(&left, &rhs, right_start, w.alt)
                {
                    rhs = rate;
                }
                let whole = min == CONVERSION
                    && self
                        .words
                        .get(start)
                        .is_some_and(|t| t.token.span.start == left.span().start);
                let (facts, action) =
                    self.score_relation(w.alt, &left, &rhs, whole, right_start..self.at)?;
                // A rate applied to its written denominator suggests a price
                // when its numerator can be read as an exchange unit.
                if action == Action::ApplyRightRate
                    && facts.denominator
                    && facts.right_rate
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
                    self.penalty = self.penalty.saturating_sub(weights::CURRENCY_RATE);
                }
                // A written denominator takes precedence over supplying
                // the count's unit and starting a second prefixed amount.
                if action == Action::UnitPrice
                    && self.is("/")
                    && let (Some(name), Some(amount)) = (self.get(1), self.get(2))
                    && name.alt.unit.is_some()
                    && self.prefix_amount(2)
                    && self
                        .parser
                        .entries(&folded_key(&name.token.text))
                        .any(|(_, unit)| unit.written_after && !unit.written_before)
                {
                    return Err(error(Reason::MissingOperator, amount.token.span));
                }
                if action == Action::UnitPrice
                    && w.alt.multiple
                    && !rhs
                        .units
                        .first()
                        .and_then(|f| self.parser.data.units.get(&f.id))
                        .is_some_and(|u| u.standard.is_some())
                {
                    self.penalty = self.penalty.saturating_add(weights::IMPLAUSIBLE_PRICE);
                }
                if w.alt.has(|p| matches!(p, Sides)) {
                    // A word that can also divide joins sides if their
                    // product has a unit. A multiplication word multiplies.
                    if facts.side
                        && !facts.left_percent
                        && (facts.left_plain || facts.same)
                        && (self.divides(w.token)
                            || !self.parser.has_sense(&folded_key(&w.token.text), |s| {
                                matches!(s, Sense::Operator(Operator::Multiply))
                            }))
                    {
                        self.penalty = self.penalty.saturating_sub(weights::SIDES);
                    } else if action == Action::EqualSides && !left.grouped {
                        self.penalty = self.penalty.saturating_add(weights::IMPLIED_COUNT);
                    }
                    if facts.right_plain
                        && facts.left_plain
                        && !facts.left_percent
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
                } else {
                    self.penalty = self.penalty.saturating_sub(weights::EXPLICIT_TARGET)
                }
                left = self.target(left, true)?;
                self.end_of_conversion()?;
                continue;
            }
            if min <= JOIN && matches!(left.kind(), Kind::Date | Kind::Time) && self.starts_value()
            {
                let span = self.span();
                let next = self.expression(POWER)?;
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
            if let Some(adjacent) =
                relation(self.parser.defaults.iter().copied(), Position::Implicit)
                && min <= adjacent.level
                && (self.starts_value()
                    || self.unit().is_some_and(|u| u.written_before)
                        && self.get(1).is_some_and(|w| w.token.value().is_some()))
                && !left.grouped
            {
                let saved = self.at;
                let rhs = self.expression(adjacent.right_level())?;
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
                let post = self.word().and_then(|w| w.alt.relation(Position::After));
                // A case ending followed by a relative marker belongs
                // to the duration. It cannot also price a preceding sum.
                if post.is_some()
                    && self.has(|p| matches!(p, RangeStartSuffix))
                    && self.has_at(1, |p| matches!(p, RelativeSuffix(_)))
                    && self
                        .words
                        .get(saved)
                        .is_some_and(|w| w.alt.number_word().is_some())
                {
                    self.at = saved;
                    return Err(self.failure(Reason::MissingOperator));
                }
                if post.is_some_and(|row| {
                    let level = row.level;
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
                    self.penalty = self.penalty.saturating_sub(weights::DESCENDING_UNITS);
                }
                let action = if let Some(row) = post {
                    let makes_total = self.has(|r| matches!(r, MakesTotal));
                    self.step();
                    suffix_end = Some(self.at);
                    if makes_total && (left.each || rhs.each) {
                        left = self.total_each(left, rhs)?;
                        continue;
                    }
                    row.decide(&facts)
                        .map_err(|_| self.failure(Reason::Syntax))?
                } else if w
                    .alt
                    .uses
                    .iter()
                    .any(|u| matches!(u, Sense::Constant(_) | Sense::Function(_)))
                {
                    Action::Skip
                } else {
                    adjacent
                        .decide(&facts)
                        .map_err(|_| self.failure(Reason::Syntax))?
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
                // A case ending can be part of the name or a separate
                // particle between the destination and a closing bracket.
                let marked = self.has(|r| matches!(r, TargetForm));
                let start = self.span();
                left = self.target(left, false)?;
                if left.moment() && self.has(|p| matches!(p, CurrentMoment)) {
                    self.step();
                }
                if self.token().is_some_and(|t| t.value().is_some()) {
                    return Err(self.failure(Reason::MissingOperator));
                }
                if let Some(next) = self.word()
                    && !(self.is(")") && (marked || next.skipped_word))
                {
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
        if self.has(|r| matches!(r, WholeSums)) {
            self.penalty = self.penalty.saturating_add(weights::CONTINUED_CONVERSION);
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
            || self.has(|p| matches!(p.infix_level(), Some(PRODUCT | PHRASE | SUM)))
                && !self.has(|r| matches!(r, Production::Target))
        {
            return Err(self.failure(Reason::Syntax));
        }
        Ok(())
    }
    // Score the semantic pair in the same order for both word orders.
    fn score_relation(
        &mut self,
        word: &Alternative,
        left: &Value,
        right: &Value,
        whole: bool,
        rhs: std::ops::Range<usize>,
    ) -> Result<(Facts, Action)> {
        let facts = self.facts(left, right);
        let row = word
            .relation(Position::Between)
            .ok_or_else(|| self.failure(Reason::Syntax))?;
        let action = row
            .decide(&facts)
            .map_err(|_| self.failure(Reason::Syntax))?;
        // In a descending sum a suffix attached to the numeral supplies
        // its unit even when the spelling can also introduce a target.
        if action == Action::Join
            && self.words.get(rhs.clone()).is_some_and(|words| {
                words.windows(2).any(|pair| {
                    matches!(pair, [number, unit] if number.token.value().is_some() && !unit.space && unit.alt.unit.is_some())
                })
            })
        {
            self.penalty = self.penalty.saturating_sub(weights::ATTACHED_UNIT_JOIN);
        }
        if left.article.is_some() || right.article.is_some() {
            self.score_articles(left, right, action);
        } else {
            let bonus = self.relation_bonus(word, &facts, left, right, whole, rhs);
            self.penalty = self.penalty.saturating_sub(bonus);
        }
        // Where the word has other roles, taking this share of the amount or
        // reducing the amount by it precedes the quotient of the two.
        if action == Action::Divide
            && facts.left_part
            && word.multiple
            && word.has(|p| matches!(p, Divisor))
        {
            self.penalty = self.penalty.saturating_add(weights::DIVISOR_INFIX);
        }
        // A distributive word asks for the amount of a measure. A multiple
        // that is spelled like a unit gives way to it there.
        let amount = match action {
            Action::Divide if word.has(|p| matches!(p, JoinUnits)) => Some(right),
            Action::ReverseDivide if word.has(|p| matches!(p, UnitFirst)) => Some(left),
            _ => None,
        };
        if let Some(amount) = amount.filter(|a| a.plain())
            && let end = amount.span().end
            && let Some(last) = self.words.iter().find(|w| w.token.span.end == end)
            && self
                .parser
                .entries(&folded_key(&last.token.text))
                .any(|(_, u)| u.written_after)
        {
            self.penalty = self.penalty.saturating_add(weights::BARE_DIVISOR);
        }
        Ok((facts, action))
    }
    fn relation_bonus(
        &self,
        word: &Alternative,
        f: &Facts,
        left: &Value,
        right: &Value,
        whole: bool,
        rhs: std::ops::Range<usize>,
    ) -> i32 {
        let leading = word.has(|p| matches!(p, LeadingRate));
        let distributes = leading || word.has(|p| matches!(p, Lasting));
        let end = self.word().is_none() || self.is(")");
        let target = self.has(|p| matches!(p, Production::Target));
        if word.multiple && !(leading && f.reverse_cancels && target) {
            if f.reverse_cancels && end && (!f.left_rate || leading) && distributes {
                return if f.exact_below || leading {
                    weights::EXACT_RATE
                } else {
                    weights::COMPATIBLE_RATE
                };
            }
            return 0;
        }
        let compatible = if leading {
            (f.right_rate || f.left_rate) && (f.cancels || f.reverse_cancels || f.numerator)
        } else {
            (f.cancels || f.reverse_cancels) && !self.word().is_some_and(|t| t.alt.multiple)
        };
        if !compatible {
            return 0;
        }
        // A shared denominator can also convert the numerator.
        let single = whole
            && (end || self.target_start(false) && self.get(1).is_none_or(|w| w.token.text == ")"))
            && left.single_amount()
            && right.single_amount()
            && !self
                .words
                .get(rhs)
                .unwrap_or_default()
                .iter()
                .any(|t| t.alt.multiple && t.alt.has(|r| matches!(r, JoinUnits)));
        if distributes && (single || target) {
            weights::SINGLE_RATE
        } else if f.reverse_cancels && f.exact_below && end {
            weights::EXACT_DIVISOR
        } else {
            weights::CANCELLATION
        }
    }
    // Continue a quantity through its written denominator. Keep the
    // ordinary left-to-right reading unless the resulting rate fits.
    fn complete_rate(
        &mut self,
        amount: &Value,
        term: &Value,
        start: usize,
        connector: &Alternative,
    ) -> Option<Value> {
        if self.probing_rate || self.words.len() > 64 || self.depth >= Self::MAX_DEPTH {
            return None;
        }
        let leading = connector.has(|p| matches!(p, LeadingRate));
        let total =
            !leading && term.shape.rate() && self.has(|p| matches!(p, Lasting | LeadingRate));
        let divisor = self.is("/") || !term.plain() && self.has(|p| matches!(p, JoinUnits));
        let ratio = (term.plain() || !leading) && self.has(|p| matches!(p, WholeSums));
        let rate = (divisor || ratio) && (leading || connector.has(|p| matches!(p, Lasting)));
        if !(total || rate) {
            return None;
        }
        if leading && term.shape.rate() && !amount.shape.rate() {
            let direct = self.facts(amount, term);
            if direct.numerator || direct.denominator {
                return None;
            }
        }
        let mut probe = self.retry().ok()?;
        probe.at = self.at;
        probe.depth = self.depth.saturating_add(1);
        probe.elapsed = self.elapsed;
        probe.relative_amount = self.relative_amount;
        probe.probing_rate = true;
        probe.alternate_scope = self.alternate_scope;
        let rate = probe
            .continue_expression(start, term.clone(), PRODUCT, divisor)
            .ok()?;
        if probe.at <= self.at || rate.each {
            return None;
        }
        // Parentheses around the numerator do not detach a following
        // unit. Keep it even if that makes the rate incompatible.
        if leading && term.grouped && divisor && self.unit_after(1).is_some() {
            self.accept_probe(&probe);
            return Some(rate);
        }
        if total && !rate.shape.rate() {
            let facts = self.facts(amount, term);
            if !facts.reverse_cancels || facts.cancels {
                return None;
            }
        } else {
            if !matches!(
                rate.node.kind,
                Expr::Binary(Operator::Divide, ..) | Expr::PerUnit(..)
            ) {
                return None;
            }
            let facts = self.facts(amount, &rate);
            let fits = if leading {
                // A shared connector can relate the completed product
                // to another operand. A literal divisor instead belongs
                // to the rate even if the dimensions are incompatible.
                facts.numerator
                    || facts.denominator
                    || facts.right_written && self.word().is_some_and(|w| !w.alt.multiple)
            } else {
                facts.reverse_cancels
            };
            if !fits {
                return None;
            }
        }
        self.accept_probe(&probe);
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
            || second && self.has_at(1, |p| matches!(p, UnitQuestion))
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
            self.penalty = self.penalty.saturating_add(weights::IMPLIED_UNIT);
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

    fn primary(&mut self, min: u8) -> Result<Value> {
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
            && (!self.at_start() || !self.has(|p| matches!(p, LeadingRate)))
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
            && self.has_at(2, |r| matches!(r, Production::Target))
            && self.unit_after(3).is_some()
        {
            self.step();
            return self.implied_one();
        }
        if min <= JOIN
            && let Some(value) = self.day_question()?
        {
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
        if self.at_start() && self.has(|r| matches!(r, LeadingRate)) {
            self.step();
            let rate_start = self.at;
            let rate = self.expression(JOIN)?;
            if rate.each {
                return Err(incompatible(self.from(span)));
            }
            if self.has(|r| matches!(r, Lasting)) {
                return Ok(rate);
            }
            let rate_end = self.at;
            let separated = self.word().is_some_and(|w| w.space);
            let amount = self.expression(JOIN)?;
            // A measured argument can delimit itself in compact notation.
            if !separated && amount.units.is_empty() {
                return Err(error(Reason::Syntax, amount.span()));
            }
            let (_, action) =
                self.score_relation(word.alt, &amount, &rate, true, rate_start..rate_end)?;
            return self.apply(action, amount, rate);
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
                return Err(self.failure(Reason::Syntax));
            }
            grouped = true;
            v.grouped = true;
            v
        } else if let Some(v) = self.read_number()? {
            v
        } else if let Some(v) = self.named_value()? {
            v
        } else if self.has(|r| matches!(r, ImpliedOne)) {
            self.step();
            if !self.unit_start() {
                return Err(error(Reason::Syntax, span));
            }
            Value::number(Fraction::one(), span)
        } else if let Some(s) = self.unit() {
            if s.written_before && self.prefix_amount(1) {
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
            && !(self.list_argument && self.alternate_scope == Some(self.at))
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
                        self.penalty = self.penalty.saturating_sub(weights::PREFIX_SCALE);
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
        // Before nothing that the numeral can count, the word is not an article
        // and can be a unit.
        if value.fractional_component()
            && (self.unit_after(1).is_some() || self.has_at(1, |p| matches!(p, Percentage)))
            && let Some(article) = self
                .word()
                .filter(|w| w.alt.has(|r| matches!(r, ImpliedOne)))
        {
            value.article = Some(if article.alt.rate_article {
                Article::Rate
            } else {
                self.step();
                Article::Measure
            });
        }
        if value.plain()
            && let Some(unit) = self.unit()
            && !unit.written_after
            && unit.reading.factors.iter().all(|(_, n)| *n < 0)
            && self.has_at(1, |p| matches!(p, UnitQuestion))
        {
            // A full rate name may already include its own count.
            // A preceding number is then the numerator, not a count
            // of the named unit.
            let counted = value.span().end <= self.span().start
                && unit.text.split_whitespace().next().is_some_and(|first| {
                    self.parser.has_sense(
                        &folded_key(first),
                        |s| matches!(s, Sense::Number(n) if n.value.is_one()),
                    )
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
            // in the numerator when the numeral introduces it.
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
                    return Err(self.failure(Reason::Syntax));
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
