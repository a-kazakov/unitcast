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
    pub fn question(&mut self) -> Result<Option<Value>> {
        if !self.default(|p| matches!(p, AdjacentTarget)) {
            return Ok(None);
        }
        let start = self.span();
        let asking = self.has(|r| matches!(r, UnitQuestion))
            && self.has(|r| matches!(r, Production::Target));
        let offset = usize::from(asking);
        let Some(unit) = self
            .get(offset)
            .and_then(|w| w.alt.unit)
            .and_then(|i| self.parser.data.spellings.get(i))
        else {
            return Ok(None);
        };
        if !unit.reading.count.is_one() {
            return Ok(None);
        }
        let Some(separator) = self.get(offset.saturating_add(1)) else {
            return Ok(None);
        };
        let range = separator.alt.has(|p| matches!(p, RangeStart | RangeEnd));
        let inverted = separator.alt.has(|p| matches!(p, UnitFirst));
        let explicit = separator.alt.has(|p| matches!(p, Production::Target));
        let division =
            separator.token.text == "/" || separator.alt.has(|p| matches!(p, UnitQuestion));
        let after = self.get(offset.saturating_add(2));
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
            self.step()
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
        if !range && (explicit || division) {
            self.step();
            if asking && self.has(|p| matches!(p, JoinUnits)) {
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
        let units = self.spelled(unit, span, 1);
        if explicit && !asking && source.shape.dim != self.parser.shape(&units).dim {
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
