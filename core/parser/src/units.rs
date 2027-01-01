use crate::{algebra::*, grammar::Reader, lexicon::Sense, search::Result, *};
use Production::*;
use unitcast_number::{One, integer};
pub(crate) struct Written {
    pub list: Vec<UnitFactor>,
    pub part: bool,
    pub count: Fraction,
}
impl<'a> Reader<'a> {
    pub fn unit(&self) -> Option<&'a UnitSpelling> {
        self.parser.data.spellings.get(self.word()?.alt.unit?)
    }
    pub fn has_plain_spelling(&self, text: &str, id: &str) -> bool {
        self.parser.entries(&folded_key(text)).any(|(_, other)| {
            other.written_after
                && matches!(other.reading.factors.as_slice(), [(positive, 1)] if positive == id)
        })
    }
    /// A unit with its possible power, excluding signs that introduce a following amount.
    pub fn prefix_amount(&self, offset: usize) -> bool {
        self.get(offset).is_some_and(|w| {
            w.token.value().is_some()
                || w.token.text == "("
                || w.token.text == "-"
                    && self.get(offset.saturating_add(1)).is_some_and(|n| !n.space)
                || w.alt.number_word().is_some()
                || matches!(w.token.kind, TokenKind::Fraction(..))
                || w.alt.uses.iter().any(|s| matches!(s, Sense::Function(_)))
        })
    }
    pub fn unit_after(&self, offset: usize) -> Option<&'a UnitSpelling> {
        let first = self.get(offset)?;
        let index = if first.alt.uses.iter().any(|s| matches!(s, Sense::Prefix(_))) {
            offset.saturating_add(1)
        } else {
            offset
        };
        let entry = self.parser.data.spellings.get(self.get(index)?.alt.unit?)?;
        if !entry.written_after
            || entry.written_before && self.prefix_amount(index.saturating_add(1))
        {
            None
        } else {
            Some(entry)
        }
    }
    pub fn unit_start(&self) -> bool {
        self.unit()
            .is_some_and(|s| s.written_after && !self.has(|p| matches!(p, TargetForm)))
            || self
                .word()
                .is_some_and(|w| w.alt.uses.iter().any(|s| matches!(s, Sense::Prefix(_))))
    }
    pub fn spelled(&self, s: &UnitSpelling, span: Span, sign: i32) -> Vec<UnitFactor> {
        let span = match s.reading.factors.as_slice() {
            [(id, -1)] if !s.written_after => self.denominator_span(&s.text, id, span),
            _ => span,
        };
        s.reading
            .factors
            .iter()
            .map(|(id, n)| UnitFactor::new(id, n.saturating_mul(sign), span))
            .collect()
    }
    // Some languages write the denominator and its preposition as
    // one word. Associate the label with the unit when both pieces are known.
    fn denominator_span(&self, name: &str, id: &str, span: Span) -> Span {
        if name.encode_utf16().count() != span.end.saturating_sub(span.start) {
            return span;
        }
        // Before an explicit amount this is the complete prefix of
        // that amount. It has no separate token for the relation.
        let next = self
            .words
            .partition_point(|w| w.token.span.start < span.end);
        if self
            .words
            .get(next)
            .is_some_and(|w| w.token.value().is_some())
        {
            return span;
        }
        self.parser.denominator_stem(name, id, span)
    }
    /// A name for a rate can also spell out its numerator and
    /// denominator separately. In a quantity, associate each visible label
    /// with the matching word. A single symbol still has a single span.
    fn rate_spans(&self, units: &mut [UnitFactor], span: Span) {
        let [numerator, denominator] = units else {
            return;
        };
        let Some(raw) = span.text(&self.query.text) else {
            return;
        };
        let mut words = raw.split_whitespace();
        let (Some(first), Some(_), Some(last), None) =
            (words.next(), words.next(), words.next(), words.next())
        else {
            return;
        };
        let names = |name: &str, unit: &UnitFactor| {
            self.parser.entries(&folded_key(name)).any(|(_, entry)| {
                matches!(entry.reading.factors.as_slice(), [(id, 1)] if *id == unit.id)
            })
        };
        // A compound name takes precedence unless its last word
        // has another grammatical use and the query continues.
        let role = |word: &str| {
            self.parser
                .words
                .get(&folded_key(word))
                .is_some_and(|entries| entries.iter().any(|w| matches!(w.sense, Sense::Role(..))))
        };
        if self.token().is_some()
            && role(last)
            && names(first, numerator)
            && names(last, denominator)
        {
            numerator.span.end = span.start.saturating_add(first.encode_utf16().count());
            denominator.span.start = span.end.saturating_sub(last.encode_utf16().count());
        }
    }

    pub fn read_units(&mut self, target: bool, inverted: bool) -> Result<Written> {
        let mut sign = if inverted { -1i32 } else { 1 };
        let mut list = Vec::new();
        let mut count = Fraction::one();
        let mut part = false;
        let mut amount = None;
        let start = self.span();
        loop {
            let prefix = self.span();
            let mut power = 1i32;
            if let Some(n) = self.word().and_then(|w| {
                w.alt.uses.iter().find_map(|s| {
                    if let Sense::Prefix(n) = s {
                        Some(*n)
                    } else {
                        None
                    }
                })
            }) {
                power = n;
                self.step();
            }
            let before = power;
            power = 1;
            let span = self.span();
            let entry = self.unit().ok_or_else(|| self.failure(Reason::Syntax))?;
            // A rate whose numerator cancels the measured quantity is
            // stronger evidence than the usual reading of its short name.
            if sign < 0
                && !target
                && !list.is_empty()
                && self.token().is_some_and(|token| token.text == entry.text)
                && let [(id, 1)] = entry.reading.factors.as_slice()
                && let Some(rate) = self.parser.data.units.get(id).and_then(|u| u.rate.as_ref())
                && rate.numerator == self.parser.shape(&list).dim
            {
                // Even a symbol with several calendar variants ahead of
                // it remains a valid reading when it cancels exactly.
                self.penalty = self.penalty.saturating_sub(15_000);
            }
            self.step();
            if !entry.reading.count.is_one() {
                if !list.is_empty() || inverted || target {
                    return Err(error(
                        Reason::Syntax,
                        if inverted {
                            Span {
                                start: span.start,
                                end: span.start.saturating_add(
                                    entry
                                        .text
                                        .split_whitespace()
                                        .next()
                                        .unwrap_or_default()
                                        .encode_utf16()
                                        .count(),
                                ),
                            }
                        } else {
                            span
                        },
                    ));
                }
                count = entry.reading.count.clone();
            }
            if amount.is_none() && ((entry.part && (!list.is_empty() || inverted)) || part) {
                return Err(error(Reason::Syntax, span));
            }
            if list.is_empty() {
                part = entry.part
            }
            if self.take("^") {
                let negative = self.take("-");
                let n = self.whole_at(0).ok_or_else(|| {
                    if self.token().is_some_and(|t| t.value().is_some()) {
                        error(Reason::InvalidNumber, span.union(self.span()))
                    } else {
                        self.failure(Reason::Syntax)
                    }
                })?;
                power = if negative { n.saturating_neg() } else { n };
                self.step()
            } else if let Some(n) = self.exponent() {
                power = n;
                self.step()
            } else if self
                .words
                .get(self.at.saturating_sub(1))
                .is_some_and(|w| w.token.kind == TokenKind::Word)
                && self
                    .word()
                    .is_some_and(|w| !w.space && w.token.text.len() == 1)
                && matches!(self.small_integer(), Some(2..=9))
                && self
                    .get(1)
                    .is_none_or(|n| n.space || n.token.kind != TokenKind::Word)
            {
                power = self.small_integer().unwrap_or(1);
                self.step();
            }
            if power == 0 || power.unsigned_abs() > 10_000 {
                return Err(error(Reason::InvalidNumber, span.union(self.previous())));
            }
            if (entry.part || !entry.reading.count.is_one()) && (before != 1 || power != 1) {
                return Err(error(Reason::Syntax, span));
            }
            // In a written quotient a prefix describes the numerator and
            // a suffix the denominator. In a single name both apply to it.
            let quotient = entry.reading.factors.iter().any(|(_, n)| *n < 0)
                && entry.reading.factors.iter().any(|(_, n)| *n > 0);
            let mut units = self.spelled(entry, span, 1);
            if !inverted && quotient && entry.text.contains(' ') {
                self.rate_spans(&mut units, span);
            }
            if before > 1
                && let [unit] = units.as_mut_slice()
                && unit.span.end < span.end
                && let Some(text) = prefix.union(unit.span).text(&self.query.text)
                && self.parser.entries(&folded_key(text)).any(|(_, name)| {
                    matches!(name.reading.factors.as_slice(), [(id, n)] if *id == unit.id && *n == before)
                })
            {
                unit.span = prefix.union(unit.span);
            }
            if power > 1 && self.previous().start == span.end
                && let [unit] = units.as_mut_slice()
                && let Some(text) = self.from(span).text(&self.query.text)
                && self.words.get(self.at.saturating_sub(1)).is_some_and(|w| text.ends_with(&w.token.text) || matches!(w.token.kind, TokenKind::Exponent(_)))
                && self.parser.entries(&folded_key(text)).any(|(_, name)| {
                    matches!(name.reading.factors.as_slice(), [(id, exponent)] if *id==unit.id && *exponent==power)
                })
            {
                unit.span = self.from(span);
            }
            for unit in &mut units {
                let n = if !quotient {
                    before.saturating_mul(power)
                } else if unit.exponent < 0 {
                    power
                } else {
                    before
                };
                unit.exponent = unit.exponent.saturating_mul(n).saturating_mul(sign);
            }
            if let Some((n, join)) = amount.take() {
                // Only one simple unit can follow a written divisor count.
                let [factor] = units.as_mut_slice() else {
                    return Err(error(Reason::Syntax, join));
                };
                if factor.exponent != -1 {
                    return Err(error(Reason::Syntax, join));
                }
                factor.count = n;
                list.extend(units);
                break;
            }
            list.extend(units);
            if list.len() > 16 {
                return Err(error(Reason::TooComplex, self.from(start)));
            }
            if target
                && self.unit().is_some_and(|u| {
                    !u.written_after && u.reading.factors.iter().all(|(_, n)| *n < 0)
                })
            {
                sign = 1;
                continue;
            }
            let slash = self.is("/") || self.has(|p| matches!(p, JoinUnits));
            if !slash && !self.is("*") {
                break;
            }
            let Some(next) = self.get(1) else { break };
            if self.has(|p| matches!(p, AmountEach)) && self.conversion_follows() {
                break;
            }
            if slash
                && !target
                && self.word().is_some_and(|w| w.alt.multiple)
                && let Some(other) = self.unit_after(1)
            {
                let rhs = self.parser.shape(&self.spelled(other, next.token.span, 1));
                let lhs = self.parser.shape(&list);
                // When the joining word can also start a conversion,
                // prefer one written quotient on each side over stacking
                // unrelated denominators in a single unit.
                if !lhs.below.is_empty() {
                    self.penalty = self.penalty.saturating_add(15_000);
                } else if lhs.above.contains(&rhs.dim) {
                    self.penalty = self.penalty.saturating_add(2200);
                }
            }
            if slash && next.token.text == "(" && self.unit_after(2).is_some() {
                self.step();
                self.step();
                if self.depth >= 40 {
                    return Err(error(Reason::TooComplex, self.from(start)));
                }
                self.depth = self.depth.saturating_add(1);
                let mut nested = self.read_units(target, false)?;
                if !inverted {
                    for f in &mut nested.list {
                        f.exponent = f.exponent.saturating_neg()
                    }
                }
                self.depth = self.depth.saturating_sub(1);
                if !self.take(")") {
                    return Err(self.failure(Reason::Syntax));
                }
                list.extend(nested.list);
                // After a grouped denominator, another slash still
                // belongs to this unit, even on the right of a product.
                if self.is("/") && self.unit_after(1).is_some_and(|u| u.reading.count.is_one()) {
                    self.step();
                    sign = -1;
                    continue;
                }
                break;
            }
            if target
                && slash
                && let Some(n) = next.token.value()
                && self.get(2).is_some_and(|w| w.alt.unit.is_some())
            {
                if !n.is_integer() || n <= &integer(0) {
                    return Err(self.failure(Reason::Syntax));
                }
                if self.word().is_some_and(|w| w.alt.multiple) {
                    self.penalty = self.penalty.saturating_add(10_000);
                }
                amount = Some((n.to_integer(), self.span()));
                self.step();
            } else if self.unit_after(1).is_none_or(|u| !u.reading.count.is_one()) {
                break;
            }
            sign = if slash { -1 } else { 1 };
            self.step();
        }
        Ok(Written { list, part, count })
    }
    fn reciprocal_target(&self, offset: usize) -> bool {
        self.whole_at(offset) == Some(1)
            && self
                .get(offset.saturating_add(1))
                .is_some_and(|w| w.token.text == "/")
            && self.unit_after(offset.saturating_add(2)).is_some()
    }
    pub fn next_target(&self) -> bool {
        self.reciprocal_target(1)
            || self.get(1).is_none_or(|w| {
                w.alt.unit.is_some_and(|id| {
                    !self
                        .parser
                        .data
                        .spellings
                        .get(id)
                        .is_some_and(|u| u.written_before && self.prefix_amount(2))
                }) || w.alt.zone.is_some()
                    || w.alt.has(|r| {
                        matches!(
                            r,
                            RadixLiteral
                                | RadixPrefix
                                | RationalFormat
                                | RomanFormat
                                | WeekdayQuestion
                                | Epoch
                                | Percentage
                                | ZoneFirst
                        )
                    })
                    || w.alt.uses.iter().any(|s| matches!(s, Sense::Prefix(_)))
            })
    }
    // A question word can separate two parts of a single name.
    // Keep that reading when the first part already names the destination.
    fn same_destination(&self, prior: &[UnitFactor], next: &[UnitFactor]) -> bool {
        let ([previous], [last]) = (prior, next) else {
            return false;
        };
        let gap = Span {
            start: previous.span.end,
            end: last.span.start,
        };
        gap.text(&self.query.text).is_some_and(|s| !s.trim().is_empty())
            && previous.span.text(&self.query.text).is_some_and(|name| {
                self.parser.entries(&folded_key(name)).any(|(_, unit)| {
                    matches!(unit.reading.factors.as_slice(), [(id, exponent)] if id == &last.id && *exponent == last.exponent)
                })
            })
    }

    /// A marker that ends an amount stays with it before a conversion.
    /// A spelling before a power, sign or another conversion is itself
    /// a unit. Resolve consecutive ambiguous spellings from the right.
    fn conversion_follows(&self) -> bool {
        let mut conversion = false;
        for pair in self.words.windows(2).skip(self.at.saturating_add(1)) {
            let [marker, name] = pair else { break };
            if !self.converts(marker.token)
                || name.alt.unit.is_none()
                    && self
                        .parser
                        .entries(&folded_key(&name.token.text))
                        .next()
                        .is_none()
            {
                break;
            }
            conversion = !conversion;
        }
        conversion
    }

    fn has_role(&self, token: &Token, role: impl Fn(Production) -> bool) -> bool {
        self.parser
            .words
            .get(&folded_key(&token.text))
            .is_some_and(|entries| {
                entries
                    .iter()
                    .any(|w| matches!(w.sense, Sense::Role(p, _) if role(p)))
            })
    }

    pub fn converts(&self, token: &Token) -> bool {
        self.has_role(token, |p| matches!(p, Production::Target))
    }

    pub fn divides(&self, token: &Token) -> bool {
        self.has_role(token, |p| matches!(p, JoinUnits))
    }

    /// Only a bare number takes its own unit. The last digit of a
    /// complete calendar date or clock reading belongs to that reading.
    fn ends_in_number(&self, value: &Value) -> bool {
        let mut node = value.node.as_ref();
        let last = self.previous();
        let end = last.end;
        if let Expr::Binary(Operator::Subtract, left, right) = &node.kind {
            let clock = |n: &Node| matches!(n.kind, Expr::Time(..) | Expr::Moment(..));
            if (left.span == last || right.span == last)
                && clock(left)
                && clock(right)
                && self
                    .at
                    .checked_sub(1)
                    .and_then(|i| self.words.get(i))
                    .is_some_and(|w| w.token.value().is_some())
            {
                return true;
            }
        }
        while let Expr::Binary(_, _, right) = &node.kind {
            node = right;
        }
        matches!(node.kind, Expr::Number(..)) && node.span.end == end
    }

    pub fn target_start(&self, explicit: bool) -> bool {
        self.unit_start()
            || self.word().is_some_and(|w| {
                w.alt.zone.is_some()
                    || w.alt.has(|p| {
                        matches!(
                            p,
                            RadixPrefix
                                | RadixLiteral
                                | RationalFormat
                                | RomanFormat
                                | WeekdayQuestion
                                | Epoch
                                | TargetForm
                                | ZoneFirst
                        ) || explicit && matches!(p, Percentage)
                    })
            })
    }
    pub fn target(&mut self, value: Value, explicit: bool) -> Result<Value> {
        let first = self.span();
        let Some(word) = self.word() else {
            return Err(self.failure(Reason::Incomplete));
        };
        let target = if word.alt.zone.is_some() || self.has(|p| matches!(p, ZoneFirst)) {
            crate::Target::Zone(
                self.zone(false)?
                    .ok_or_else(|| self.failure(Reason::Syntax))?,
            )
        } else if self.has(|r| matches!(r, Percentage)) {
            self.step();
            crate::Target::Percent
        } else if self.has(|r| matches!(r, WeekdayQuestion)) {
            self.step();
            crate::Target::Day(None)
        } else if self.has(|r| matches!(r, RomanFormat)) {
            let phrase = word.token.text.clone();
            self.step();
            crate::Target::Roman(phrase)
        } else if self.has(|r| matches!(r, RationalFormat)) {
            let phrase = word.token.text.clone();
            self.step();
            crate::Target::Rational(phrase)
        } else if self.has(|r| matches!(r, Epoch)) {
            self.step();
            crate::Target::Timestamp
        } else if let Some((part, n)) = word
            .alt
            .roles()
            .find(|(r, _)| matches!(r, RadixPrefix | RadixLiteral))
        {
            self.step();
            let radix = if matches!(part, RadixPrefix) {
                if self.token().is_none_or(|t| t.value().is_none()) {
                    return Err(error(Reason::Syntax, first));
                }
                let n = self.small_integer().unwrap_or_default();
                self.step();
                n
            } else {
                n.unwrap_or_default()
            };
            if !(2..=36).contains(&radix) {
                return Err(error(Reason::InvalidNumber, self.from(first)));
            }
            crate::Target::NumberBase(radix as u32)
        } else {
            let inverted = explicit && self.reciprocal_target(0);
            if inverted {
                self.step();
                self.step();
            }
            if !self.unit_start() && !self.has(|p| matches!(p, TargetForm)) {
                return Err(self.failure(if word.token.value().is_some() {
                    Reason::MissingOperator
                } else {
                    Reason::Syntax
                }));
            }
            if !explicit && self.word().is_some_and(|w| w.alt.shifted) {
                return Err(self.failure(Reason::Syntax));
            }
            let marker = !word.alt.list_member && self.converts(word.token);
            if !explicit && !self.has(|p| matches!(p, TargetForm)) {
                // After a complete conversion the connector can either
                // join its targets or start another explicit conversion.
                if word.alt.list_member
                    && self.get(1).is_some()
                    && matches!(value.node.kind, Expr::Convert(..))
                {
                    return Err(self.failure(Reason::Syntax));
                }
                if self.ends_in_number(&value) {
                    return Err(self.failure(Reason::Syntax));
                }
                if marker {
                    if let Some(next) = self.get(1) {
                        let join = self.unit().is_some_and(|entry| {
                            self.unit_after(1)
                                .is_some_and(|other| entry.reading == other.reading)
                        }) || matches!(next.token.text.as_str(), "+" | "," | ":")
                            || next.alt.has(|p| matches!(p, TargetList));
                        if !join {
                            return Err(self.failure(Reason::Syntax));
                        }
                    } else if self.words.iter().take(self.at).enumerate().any(|(i, w)| {
                        if let Some(id) = w.alt.unit {
                            return w.alt.cost > 0
                                && self.parser.data.spellings.get(id).is_some_and(|old| {
                                    self.parser
                                        .spellings(&w.token.text, self.query)
                                        .first()
                                        .is_some_and(|best| best.reading != old.reading)
                                });
                        }
                        if !w.alt.uses.iter().any(|s| matches!(s, Sense::Scale(_))) {
                            return false;
                        }
                        // When the scale and its following unit can both
                        // measure this quantity, prefer keeping the scale
                        // over reinterpreting them as a conversion.
                        let next = i.saturating_add(1);
                        let followed_by_unit = next < self.at
                            && self.words.get(next).is_some_and(|w| w.alt.unit.is_some());
                        let key = folded_key(&w.token.text);
                        let mut readings = self.parser.entries(&key).peekable();
                        readings.peek().is_some()
                            && !(followed_by_unit
                                && readings.any(|(_, spelling)| {
                                    let factors = self.spelled(spelling, w.token.span, 1);
                                    self.parser.shape(&factors).dim == value.shape.dim
                                }))
                    }) {
                        return Err(self.failure(Reason::Incomplete));
                    }
                }
            }
            let initial = self.read_units(true, inverted)?;
            let mut parts_only = initial.part;
            let mut list = vec![initial.list];
            while self
                .parser
                .defaults
                .iter()
                .any(|p| matches!(p, AdjacentTarget))
            {
                let comma = self.is(",").then_some(self.at);
                let sign = self.take("+") || self.take(",") || self.take(":");
                let conjunction = self.has(|p| matches!(p, TargetList));
                if conjunction {
                    self.step()
                }
                if !self.unit_start() {
                    // A comma without a further target separates arguments.
                    if let Some(mark) = comma
                        && !conjunction
                        && self.word().is_some()
                    {
                        self.at = mark;
                        break;
                    }
                    if sign || conjunction {
                        return Err(if explicit {
                            self.failure(Reason::Syntax)
                        } else {
                            error(Reason::Syntax, first)
                        });
                    }
                    break;
                }
                if !sign && !conjunction {
                    // A trailing conjunction cannot take another unit.
                    // After a conversion word its unit reading starts
                    // a second conversion, not an implicit list member.
                    if self.get(1).is_none() && self.word().is_some_and(|w| w.alt.list_member) {
                        if explicit {
                            break;
                        }
                        if word.alt.list_member {
                            return Err(self.failure(Reason::Incomplete));
                        }
                    }
                    if marker && list.len() == 1 {
                        self.penalty = self.penalty.saturating_add(20_000);
                    }
                    if self.token().is_some_and(|t| self.converts(t))
                        && self.get(1).is_some()
                        && !self.unit().is_some_and(|next| {
                            list.iter().any(|l| {
                                l.iter().map(|f| (&f.id, f.exponent)).eq(next
                                    .reading
                                    .factors
                                    .iter()
                                    .map(|(id, n)| (id, *n)))
                            })
                        })
                    {
                        break;
                    }
                }
                let before = self.span();
                let (position, penalty) = (self.at, self.penalty);
                let member = self.read_units(true, false)?;
                let next = member.list;
                let prior = list.first().ok_or_else(|| self.failure(Reason::Syntax))?;
                let shape = self.parser.shape(prior);
                let other = self.parser.shape(&next);
                let standard = |u: &[UnitFactor]| {
                    u.first()
                        .and_then(|f| self.parser.data.units.get(&f.id))
                        .and_then(|f| f.standard.as_ref())
                };
                if !sign
                    && !conjunction
                    && ((shape.point || other.point)
                        || self
                            .words
                            .get(self.at.saturating_sub(1))
                            .is_some_and(|w| w.space))
                    && prior
                        .iter()
                        .map(|f| (&f.id, f.exponent))
                        .eq(next.iter().map(|f| (&f.id, f.exponent)))
                {
                    let separated = prior.last().zip(next.first()).is_some_and(|(a, b)| {
                        let gap = Span {
                            start: a.span.end,
                            end: b.span.start,
                        };
                        gap.text(&self.query.text)
                            .is_some_and(|s| !s.trim().is_empty())
                    });
                    if (marker || separated || shape.point)
                        && let Some(first) = list.first_mut()
                    {
                        for (unit, repeated) in first.iter_mut().zip(&next) {
                            unit.span = unit.span.union(repeated.span);
                        }
                    }
                    continue;
                }
                // An explicit conversion can be followed by a new
                // destination. A written list still needs one standard.
                if explicit
                    && !sign
                    && !conjunction
                    && shape.dim == other.dim
                    && (shape.point || other.point || standard(prior) != standard(&next))
                    && self.word().is_none()
                    && !self.same_destination(prior, &next)
                {
                    self.at = position;
                    self.penalty = penalty.saturating_add(15_000);
                    break;
                }
                parts_only &= member.part;
                if shape.point
                    || other.point
                    || shape.dim != other.dim
                    || standard(prior) != standard(&next)
                {
                    return Err(if sign || conjunction {
                        incompatible(self.from(first))
                    } else {
                        error(Reason::Syntax, before)
                    });
                }
                if let Some(existing) = list.iter_mut().find(|entry| {
                    entry
                        .iter()
                        .map(|u| (&u.id, u.exponent))
                        .eq(next.iter().map(|u| (&u.id, u.exponent)))
                }) {
                    for (first, last) in existing.iter_mut().zip(&next) {
                        first.span = first.span.union(last.span)
                    }
                } else {
                    list.push(next)
                }
                if list.len() > 32 {
                    return Err(self.failure(Reason::TooComplex));
                }
            }
            // A part name can stand alone only with a single quantity.
            // A rate cannot acquire a new numerator from a part spelling.
            if parts_only
                && !matches!(value.kind(), Kind::Part | Kind::Angle)
                && !(value.kind() == Kind::Quantity
                    && value.shape.below.is_empty()
                    && value.shape.above.as_slice() == std::slice::from_ref(&value.shape.dim))
            {
                return Err(incompatible(value.span().union(self.previous())));
            }
            if list.len() == 1 {
                crate::Target::Unit(list.pop().unwrap_or_default())
            } else {
                crate::Target::Units(list)
            }
        };
        let span = value.span().union(self.previous());
        let value = if value.moment() && self.has(|p| matches!(p, RangeEndSuffix)) {
            let mark = self.span();
            self.step();
            self.remaining(value, mark)?
        } else {
            value
        };
        let result = self.convert(value, target, span);
        if !explicit && result.is_err() {
            return Err(error(Reason::Syntax, first));
        }
        result
    }
    fn alternative_standard(&self, unit: &UnitFactor) -> bool {
        let Some(name) = unit.span.text(&self.query.text) else {
            return false;
        };
        let standard = |id: &str| self.parser.data.units.get(id)?.standard.as_ref();
        let Some(current) = standard(&unit.id) else {
            return false;
        };
        self.parser.entries(&folded_key(name)).any(|(_, s)| {
            matches!(s.reading.factors.as_slice(), [(id, 1)]
                if standard(id).is_some_and(|other| other != current))
        })
    }

    pub fn convert(
        &mut self,
        mut value: Value,
        mut target: crate::Target,
        span: Span,
    ) -> Result<Value> {
        let shape = match &mut target {
            crate::Target::Zone(_) | crate::Target::Timestamp | crate::Target::Day(_)
                if value.moment() =>
            {
                if value.kind() == Kind::Time {
                    value = self.resolve_time(value)?
                }
                if let Expr::Convert(inner, prior, _) = &mut value.node.kind
                    && let (crate::Target::Zone(zone), crate::Target::Day(None))
                    | (crate::Target::Day(None), crate::Target::Zone(zone)) = (&*prior, &target)
                {
                    // A civil date is independent of a viewer's zone.
                    let place = (!matches!(inner.kind, Expr::Date(_))).then(|| zone.clone());
                    *prior = crate::Target::Day(place);
                    value.node.span = span;
                    return Ok(value);
                }
                Shape::of(Kind::Moment)
            }
            crate::Target::Percent
                if value.shape.dim.is_none() && !value.moment() && value.kind() != Kind::Part =>
            {
                self.numeric(&mut value, false)?;
                Shape::of(Kind::Percent)
            }
            crate::Target::NumberBase(_) | crate::Target::Rational(_) | crate::Target::Roman(_)
                if value.plain() || value.kind() == Kind::Angle =>
            {
                self.numeric(&mut value, false)?;
                Shape::default()
            }
            crate::Target::Unit(_) | crate::Target::Units(_)
                if !value.moment() && value.kind() != Kind::Part =>
            {
                let entries: &mut [Vec<UnitFactor>] = match &mut target {
                    crate::Target::Unit(u) => std::slice::from_mut(u),
                    crate::Target::Units(list) => list,
                    _ => return Err(incompatible(span)),
                };
                let first = entries.first().ok_or_else(|| incompatible(span))?;
                let mut shape = self.parser.shape(first);
                if shape.below.len() == 1
                    && value.shape.below.len() == 1
                    && self.words.iter().any(|w| w.alt.multiple)
                {
                    self.penalty = self.penalty.saturating_sub(5000);
                }
                // An attached number suffix can be an abbreviation.
                // A complete target naming its denominator confirms
                // that the suffix measured the preceding amount.
                if shape.dim == value.shape.dim
                    && let Expr::Binary(Operator::Divide, _, divisor) = &value.node.kind
                    && let Expr::Quantity(_, units) = &divisor.kind
                    && let [unit] = units.as_slice()
                    && self.parser.data.units.get(&unit.id).is_some_and(|u| {
                        shape.below.contains(&u.dimension)
                            || shape
                                .hidden
                                .as_ref()
                                .is_some_and(|rate| rate.denominator == u.dimension)
                    })
                    && unit.span.text(&self.query.text).is_some_and(|name| {
                        self.parser
                            .words
                            .get(&folded_key(name))
                            .is_some_and(|rows| {
                                rows.iter().any(|r| matches!(r.sense, Sense::Scale(_)))
                            })
                    })
                {
                    self.penalty = self.penalty.saturating_sub(500);
                }
                if first.iter().filter(|u| u.exponent < 0).count() > 1
                    && self.words.iter().any(|w| w.alt.multiple)
                {
                    self.penalty = self.penalty.saturating_add(12_000);
                }
                if !shape.below.is_empty() {
                    let mut above = first.iter().filter(|u| u.exponent > 0);
                    let repeats = above.next().is_some_and(|u| {
                        above.next().is_none()
                            && value.units.iter().any(|v| v.id == u.id && v.exponent > 0)
                            && self.parser.data.units.get(&u.id).is_some_and(|x| {
                                self.parser.usual_denominators.contains(&x.dimension)
                            })
                    });
                    let variable = first.iter().any(|u| {
                        u.exponent < 0
                            && self
                                .parser
                                .data
                                .units
                                .get(&u.id)
                                .is_some_and(|x| x.standard.is_some())
                    });
                    if repeats || variable {
                        self.penalty = self.penalty.saturating_add(
                            if shape.dim == value.shape.dim
                                && self.words.iter().any(|w| w.alt.multiple)
                            {
                                5800
                            } else {
                                60
                            },
                        )
                    }
                }
                if value.plain() && shape.dim.is_none() && shape.below.is_empty() {
                    let point = Span {
                        start: value.span().end,
                        end: value.span().end,
                    };
                    let targets = entries
                        .iter()
                        .flatten()
                        .map(|u| u.id.as_str())
                        .collect::<Vec<_>>();
                    self.open_angle(&mut value, point, None, &targets)?;
                }
                // Naming the numerator of a written rate retains its denominator.
                // This includes dimensionless divisors of a single numerator.
                let above = value
                    .shape
                    .above
                    .iter()
                    .fold(Dimension::default(), |d, a| d.product(a));
                // A marker joining the two sides of a rate cannot also
                // convert the numerator of a cancelled ratio.
                let divides = value.plain()
                    && self
                        .at
                        .checked_sub(2)
                        .and_then(|index| self.words.get(index))
                        .is_some_and(|w| {
                            w.alt.multiple
                                && w.alt.has(|p| matches!(p, Production::Target))
                                && self.divides(w.token)
                        });
                if first.iter().all(|f| f.exponent > 0)
                    && above == shape.dim
                    && !value.units.is_empty()
                    && !divides
                {
                    let factors = Self::combined_factors([(&value.units, 1)])
                        .ok_or_else(|| error(Reason::TooComplex, span))?;
                    // Retaining a divisor must not force two identical
                    // spellings in a cancelled ratio to mean different units.
                    if value.plain()
                        && let [a, b] = factors.as_slice()
                        && a.span != b.span
                        && a.span.text(&self.query.text) == b.span.text(&self.query.text)
                        && !self
                            .query
                            .choices
                            .iter()
                            .any(|choice| choice.span == a.span || choice.span == b.span)
                    {
                        return Err(incompatible(span));
                    }
                    let single = factors.iter().filter(|u| u.exponent > 0).count() == 1;
                    let below: Vec<_> = factors
                        .iter()
                        .filter(|f| {
                            f.exponent < 0
                                && (single
                                    || self
                                        .parser
                                        .data
                                        .units
                                        .get(&f.id)
                                        .is_some_and(|u| !u.dimension.is_none()))
                        })
                        .cloned()
                        .collect();
                    if !below.is_empty()
                        && shape.dim.product(&self.parser.shape(&below).dim) == value.shape.dim
                    {
                        let base = value.shape.dim.0.len() == 1
                            && value.shape.dim.0.values().all(One::is_one);
                        let cost = if value.plain()
                            || base && !value.shape.above.contains(&value.shape.dim)
                        {
                            20_000
                        } else if let [unit] = first.as_slice()
                            && factors.len() == below.len().saturating_add(1)
                            && factors
                                .iter()
                                .any(|u| u.id == unit.id && u.exponent == unit.exponent)
                            && self.alternative_standard(unit)
                        {
                            // A partial target with a choice of standards
                            // usually asks for a different one.
                            2500
                        } else if value.shape.above.is_empty()
                            || value.shape.above.iter().any(Dimension::is_none)
                        {
                            2000
                        } else {
                            1000
                        };
                        self.penalty = self.penalty.saturating_add(cost);
                        for entry in entries.iter_mut() {
                            entry.extend(below.iter().cloned());
                            // A written count can belong only to the final divisor.
                            entry.sort_by_key(|factor| !factor.count.is_one());
                        }
                        shape = self
                            .parser
                            .shape(entries.first().ok_or_else(|| incompatible(span))?);
                    }
                }
                // A denominator that cancels an entire ambiguous unit
                // should not outrank conversion to a reciprocal rate.
                if shape.dim.is_none() && !shape.below.is_empty() {
                    self.penalty = self.penalty.saturating_add(2000);
                }
                if shape.dim != value.shape.dim {
                    if entries.len() == 1 && shape.dim == value.shape.dim.inverse() {
                        self.penalty = self.penalty.saturating_add(1500);
                    } else {
                        return Err(incompatible(span));
                    }
                }
                if shape.dim.is_none() && shape.below.is_empty() && shape.above.len() == 1 {
                    shape = Shape::of(Kind::Angle)
                }
                value.units = entries.first().cloned().unwrap_or_default();
                shape
            }
            _ => return Err(incompatible(span)),
        };
        value.shape = shape;
        value.wrap(|v| Expr::Convert(v, target, false), span)
    }
}

impl Parser {
    pub(crate) fn denominator_stem(&self, name: &str, id: &str, span: Span) -> Span {
        let stem = |part: &str| {
            self.entries(&folded_key(part))
                .any(|(_, s)| matches!(s.reading.factors.as_slice(), [(other,1)] if other == id))
        };
        let role = |text: &str, test: fn(Production) -> bool| {
            self.words.get(&folded_key(text)).is_some_and(|words| {
                words
                    .iter()
                    .any(|word| matches!(word.sense,Sense::Role(p,_) if test(p)))
            })
        };
        // A written amount of one can precede the name and its ending.
        if let Some((one, rest)) = name.split_once(' ')
            && let Some((base, marker)) = rest.rsplit_once(' ')
            && stem(base)
            && role(marker, |p| matches!(p, Ignore | UnitFirst))
            && self.words.get(&folded_key(one)).is_some_and(|words| {
                words
                    .iter()
                    .any(|w| matches!(&w.sense, Sense::Number(n) if n.value.is_one()))
            })
        {
            return Span {
                start: span
                    .start
                    .saturating_add(one.encode_utf16().count())
                    .saturating_add(1),
                end: span
                    .end
                    .saturating_sub(marker.encode_utf16().count())
                    .saturating_sub(1),
            };
        }
        for (i, _) in name.char_indices().skip(1).take(64) {
            let Some((left, right)) = name.split_at_checked(i) else {
                break;
            };
            if right.starts_with(['\u{200c}', '\u{200d}']) {
                continue;
            }
            let end = |p| matches!(p, UnitFirst | Ignore | TargetForm);
            if stem(left) && (role(&format!("_{right}"), end) || role(right, end)) {
                return Span {
                    end: span.start.saturating_add(left.encode_utf16().count()),
                    ..span
                };
            }
            let start = |p| matches!(p, JoinUnits);
            if stem(right) && (role(left, start) || role(&format!("{left}_"), start)) {
                return Span {
                    start: span.end.saturating_sub(right.encode_utf16().count()),
                    ..span
                };
            }
        }
        span
    }
}
