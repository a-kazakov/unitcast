//! A target can precede its amount or interval.
use crate::{algebra::*, grammar::Reader, search::Result, *};
use Production::*;
use unitcast_number::One;
impl Reader<'_> {
    pub fn implied_one(&mut self) -> Result<Value> {
        let entry = self.unit().ok_or_else(|| self.failure(Reason::Syntax))?;
        let span = self.span();
        self.step();
        self.attach(
            Value::number(Fraction::one(), span),
            self.spelled(entry, span, 1),
            entry.part,
            &entry.reading.count,
        )
    }
    // A powered unit may be the amount or the target. A divisor between
    // two bare powered units asks how many of the first fit in the second.
    fn powered_question(&mut self) -> Result<Value> {
        let start = self.span();
        let first = self
            .unit_after(0)
            .ok_or_else(|| self.failure(Reason::Syntax))?;
        let power = self
            .word()
            .and_then(|w| {
                w.alt.uses.iter().find_map(|s| {
                    if let crate::lexicon::Sense::Prefix(power) = s {
                        Some(*power)
                    } else {
                        None
                    }
                })
            })
            .ok_or_else(|| self.failure(Reason::Syntax))?;
        self.step();
        self.step();
        let span = self.from(start);
        let factors = self.spelled(first, span, power);
        let division = self.is("/") || self.has(|p| matches!(p, UnitQuestion));
        let explicit = self.has(|p| matches!(p, Production::Target));
        let one = Value::number(Fraction::one(), span);
        if explicit || division {
            self.step();
        }
        if division || explicit && self.token().is_some_and(|t| t.value().is_some()) {
            let source = if division {
                let span = self.span();
                let next = self.read_units(false, false)?;
                self.attach(
                    Value::number(Fraction::one(), span),
                    next.list,
                    next.part,
                    &next.count,
                )?
            } else {
                self.expression(SUM)?
            };
            self.convert(source, crate::Target::Unit(factors), self.from(start))
        } else {
            let one = self.attach(one, factors, first.part, &first.reading.count)?;
            self.target(one, explicit)
        }
    }
    pub fn question(&mut self) -> Result<Option<Value>> {
        if !self.default(|p| matches!(p, AdjacentTarget)) {
            return Ok(None);
        }
        if self.unit().is_none() && self.unit_after(0).is_some() && self.get(2).is_some() {
            return self.powered_question().map(Some);
        }
        let start = self.span();
        let asking = self.has(|r| matches!(r, UnitQuestion))
            && self.has(|r| matches!(r, Production::Target));
        if asking && self.at != 0 {
            return Err(self.failure(Reason::Syntax));
        }
        if asking
            && self
                .get(1)
                .is_some_and(|w| w.alt.has(|p| matches!(p, Production::Target)))
        {
            self.step();
            self.step();
            if self.unit().is_some()
                && self
                    .get(1)
                    .is_some_and(|w| w.alt.has(|p| matches!(p, Production::Target)))
                && self.get(2).is_some_and(|w| w.alt.unit.is_some())
            {
                return self.implied_one().map(Some);
            }
            return self.expression(CONVERSION).map(Some);
        }
        let offset = usize::from(asking);
        let Some(unit) = self
            .get(offset)
            .and_then(|w| w.alt.unit)
            .and_then(|i| self.parser.data.spellings.get(i))
        else {
            return Ok(None);
        };
        if !unit.reading.count.is_one() || unit.reading.factors.iter().all(|(_, n)| *n < 0) {
            return Ok(None);
        }
        let Some(separator) = self.get(offset.saturating_add(1)) else {
            return Ok(None);
        };
        let range = separator.alt.has(|p| matches!(p, RangeStart | RangeEnd));
        let inverted = separator.alt.has(|p| matches!(p, UnitFirst));
        let explicit = separator.alt.has(|p| matches!(p, Production::Target));
        // Only the first phrase can ask a question with a leading
        // target. An ordinary conversion after a value can be grouped.
        if self.at != 0
            && (explicit
                || separator.token.text == "/"
                || range
                || separator.alt.multiple && self.converts(separator.token))
        {
            return Err(self.failure(Reason::Syntax));
        }
        let division =
            separator.token.text == "/" || separator.alt.has(|p| matches!(p, UnitQuestion));
        let after = self.get(offset.saturating_add(2));
        // An article or attached conversion particle can divide two
        // bare units when they are not convertible to one another.
        if self.at == 0
            && !asking
            && (separator.alt.has(|p| matches!(p, ImpliedOne))
                || separator.alt.has(|p| matches!(p, JoinUnits)) && after.is_some_and(|w| !w.space))
            && self.converts(separator.token)
            && after.is_some_and(|w| w.alt.unit.is_some())
            && self.get(3).is_none()
        {
            let one = self.implied_one()?;
            self.step();
            let units = self.read_units(true, false)?.list;
            self.penalty = self.penalty.saturating_add(20_000);
            if self.parser.shape(&units).dim == one.shape.dim {
                return self
                    .convert(one, crate::Target::Unit(units), self.from(start))
                    .map(Some);
            }
            let below = units
                .into_iter()
                .map(|mut u| {
                    u.exponent = u.exponent.saturating_neg();
                    u
                })
                .collect();
            return self.per_unit(one, below).map(Some);
        }
        // A question may specify a compound target before the whole
        // amount. The unit following its join then belongs to the target.
        if asking
            && separator.alt.has(|p| matches!(p, JoinUnits))
            && after.is_some_and(|w| w.alt.unit.is_some())
            && self.get(offset.saturating_add(3)).is_some_and(|w| {
                w.token.value().is_some()
                    || w.alt.number_word().is_some()
                    || w.token.text == "("
                    || w.alt.uses.iter().any(|sense| {
                        matches!(sense, crate::lexicon::Sense::Function(name) if !name.after)
                            || matches!(sense, crate::lexicon::Sense::Constant(_))
                    })
            })
        {
            let mut probe = Self::new(self.parser, self.query, self.words.clone());
            probe.depth = self.depth;
            probe.step();
            if let Ok(target) = probe.read_units(true, false)
                && let Ok(value) = probe.expression(SUM)
                && value.shape.dim == self.parser.shape(&target.list).dim
            {
                self.at = probe.at;
                self.penalty = self.penalty.saturating_add(probe.penalty);
                return self
                    .convert(value, crate::Target::Unit(target.list), self.from(start))
                    .map(Some);
            }
        }
        if asking
            && self.converts(separator.token)
            && after.is_some_and(|next| next.token.text == separator.token.text)
            && self
                .get(offset.saturating_add(3))
                .is_some_and(|next| next.alt.unit.is_some())
        {
            return Err(error(Reason::Syntax, separator.token.span));
        }
        if separator.alt.unit.is_some()
            && self.converts(separator.token)
            && let Some(connector) = after
        {
            // A second conversion word may instead introduce a
            // divisor of a complete fronted question. Try this only
            // when the connector itself is read as the amount.
            if asking
                && connector.alt.has(|r| matches!(r, ImpliedOne))
                && self.converts(connector.token)
                && self.get(4).is_some_and(|w| w.alt.unit.is_some())
                && self.get(5).is_none()
            {
                self.step();
                let target = self.spelled(unit, self.span(), 1);
                self.step();
                let one = self.implied_one()?;
                let converted = self.convert(one, crate::Target::Unit(target), self.from(start))?;
                self.step();
                let below = self.read_units(false, true)?.list;
                self.penalty = self.penalty.saturating_add(20_000);
                return self.per_unit(converted, below).map(Some);
            }
            // Without a leading question, a bare unit and an article
            // ask for one of the final unit, not a list of targets.
            if !asking
                && connector.alt.has(|r| matches!(r, TargetList))
                && self
                    .parser
                    .words
                    .get(&folded_key(&connector.token.text))
                    .is_some_and(|words| {
                        words
                            .iter()
                            .any(|w| matches!(w.sense, crate::lexicon::Sense::Role(ImpliedOne, _)))
                    })
            {
                return Err(self.failure(Reason::Syntax));
            }
        }
        if asking
            && separator.alt.unit.is_some()
            && self.converts(separator.token)
            && after.is_some_and(|w| {
                w.token.text == "/" || w.alt.has(|p| matches!(p, ImpliedOne))
                    // A silent article may separate the connector from
                    // the unit which supplies the implied amount.
                    || w.alt.unit.is_some() && (Span {
                        start: separator.token.span.end,
                        end: w.token.span.start,
                    }).text(&self.query.text).is_some_and(|s| !s.trim().is_empty())
            })
        {
            return Err(self.failure(Reason::Syntax));
        }
        if self.at == 0
            && !asking
            && division
            && after.is_some_and(|w| w.alt.unit.is_some())
            && self
                .get(3)
                .is_some_and(|w| w.alt.has(|p| matches!(p, Production::Target)))
        {
            let start = self.span();
            // A leading compound unit can name the target of the
            // following amount. Try the complete sum before one factor.
            for minimum in [SUM, PHRASE] {
                let mut source = Self::new(self.parser, self.query, self.words.clone());
                source.depth = self.depth;
                let Ok(entry) = source.read_units(true, false) else {
                    continue;
                };
                source.step();
                let Ok(value) = source.expression(minimum) else {
                    continue;
                };
                if value.shape.dim != self.parser.shape(&entry.list).dim {
                    continue;
                }
                self.at = source.at;
                self.penalty = self.penalty.saturating_add(source.penalty);
                return self
                    .convert(value, crate::Target::Unit(entry.list), self.from(start))
                    .map(Some);
            }
        }
        if !asking
            && division
            && self.get(3).is_some_and(|w| {
                w.alt.unit.is_some()
                    || w.alt.has(|p| matches!(p, Production::Target))
                    || w.token.text == "→"
            })
        {
            return Ok(None);
        }
        if !asking
            && !range
            && !inverted
            && !(division && after.is_some_and(|w| w.alt.unit.is_some()))
            && !(explicit
                && after.is_some_and(|w| {
                    w.token.value().is_some()
                        || w.alt
                            .unit
                            .and_then(|id| self.parser.data.spellings.get(id))
                            .is_some_and(|u| u.written_before)
                            && self
                                .get(offset.saturating_add(3))
                                .is_some_and(|n| n.token.value().is_some())
                        || w.alt
                            .uses
                            .iter()
                            .any(|s| matches!(s, crate::lexicon::Sense::Function(_)))
                            && self
                                .parser
                                .shape(&self.spelled(unit, start, 1))
                                .dim
                                .is_none()
                        || w.alt.number_word().is_some()
                            && self
                                .get(offset.saturating_add(3))
                                .is_some_and(|n| n.alt.unit.is_some())
                        || w.alt.has(|r| matches!(r, ImpliedOne))
                }))
        {
            return Ok(None);
        }
        if asking {
            self.step();
            if separator.alt.unit.is_some() && after.is_some_and(|w| w.token.text == "+") {
                let amount = self.implied_one()?;
                return self.target(amount, false).map(Some);
            }
        }
        let span = self.span();
        self.step();
        if inverted {
            self.step();
            let amount = self.expression(PHRASE)?;
            return self
                .per_unit(amount, self.spelled(unit, span, -1))
                .map(Some);
        }
        // An article that also asks for a unit can itself separate
        // the target from the bare name that supplies the amount.
        let asks_one = asking
            && (separator.alt.has(|p| matches!(p, ImpliedOne))
                || separator
                    .alt
                    .number_word()
                    .is_some_and(|n| n.value.is_one()))
            && self
                .parser
                .words
                .get(&folded_key(&separator.token.text))
                .is_some_and(|words| {
                    words
                        .iter()
                        .any(|w| matches!(w.sense, crate::lexicon::Sense::Role(UnitQuestion, _)))
                });
        if !range && (explicit || division || asks_one) {
            self.step();
            if asking
                && self.has(|p| matches!(p, JoinUnits | Production::Target))
                && self.token().is_some_and(|w| w.text != separator.token.text)
                && !self.has(|p| matches!(p, RangeEnd))
                && (!self.has(|p| matches!(p, ImpliedOne))
                    || self.token().is_some_and(|t| {
                        self.parser
                            .words
                            .get(&folded_key(&t.text))
                            .is_some_and(|entries| {
                                entries.iter().any(|w| {
                                    matches!(w.sense, crate::lexicon::Sense::Role(Ignore, _))
                                })
                            })
                    }))
                && !self.word().is_some_and(|w| w.alt.number_word().is_some())
            {
                self.step()
            }
        }
        let source = if let Some(other) = self.unit()
            && self.get(1).is_none_or(|w| w.token.value().is_none())
        {
            if unit.singular == Some(Singular::Asked) && other.singular != Some(Singular::Whole) {
                let mut one = Value::number(Fraction::one(), span);
                one = self.attach(
                    one,
                    self.spelled(unit, span, 1),
                    unit.part,
                    &unit.reading.count,
                )?;
                return self.target(one, true).map(Some);
            }
            self.implied_one()?
        } else {
            self.expression(SUM)?
        };
        // Only a conversion that can also connect two quantities
        // introduces the amount after a bare target.
        if explicit
            && !asking
            && !range
            && !division
            && !separator.alt.has(|p| matches!(p, Infix(CONVERSION, ..)))
        {
            return Err(incompatible(self.from(start)));
        }
        let units = self.spelled(unit, span, 1);
        if division && !asking && source.shape.dim != self.parser.shape(&units).dim {
            return Err(error(Reason::Syntax, span));
        }
        if explicit && !asking && source.plain() && !self.parser.shape(&units).dim.is_none() {
            return Err(error(Reason::MissingOperator, source.span()));
        }
        if explicit
            && (!asking
                || self.has(|p| matches!(p, Production::Target))
                    && matches!(source.node.kind, Expr::Binary(..)))
            && source.shape.dim != self.parser.shape(&units).dim
        {
            let one = self.attach(
                Value::number(Fraction::one(), span),
                units,
                false,
                &Fraction::one(),
            )?;
            return self.binary(Operator::Divide, one, source).map(Some);
        }
        let target = crate::Target::Unit(units);
        self.convert(source, target, self.from(start))
            .map(Some)
            .map_err(|e| {
                if division {
                    error(Reason::Syntax, span)
                } else {
                    e
                }
            })
    }
}
