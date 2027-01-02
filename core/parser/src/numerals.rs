//! Numerals in digits and in words. Each part continues the numeral that
//! comes before it by one of the rows below, so nothing is read twice.
use crate::weights;
use crate::{
    algebra::*,
    grammar::{Reader, WordAt},
    lexicon::Sense,
    relation::decide,
    search::Result,
    *,
};
use NumberWordKind as K;
use Production::*;
use std::ops::{Add, Mul};
use unitcast_number::{CheckedDiv, One, Zero, decimal, integer};

/// What a row may know about a numeral and the part that follows it.
#[derive(Clone, Debug, Default)]
pub(crate) struct NumeralFacts {
    half: bool,
    fraction: bool,
    scale: bool,
    small: bool,
    joined: bool,
    /// Something other than the implied one comes before the part.
    begun: bool,
    /// The numeral is written in digits or ends in a fraction.
    complete: bool,
    /// The numeral ends in a fraction, which a scale multiplies as a whole.
    quotient: bool,
    /// The scale is below all larger scales that the numeral has already.
    descending: bool,
    /// The last part leaves room for a number of this size.
    open: bool,
}

#[derive(Clone, Copy, Debug)]
pub(crate) enum NumeralAction {
    AddHalf,
    Divide,
    AddFraction,
    Multiply,
    Scale,
    AddUnits,
}

pub(crate) const NUMERAL: &[Reduction<NumeralFacts, NumeralAction>] = reductions!(
    NumeralFacts, NumeralAction, |n|
    half: n.half && n.begun => AddHalf,
    numerator: n.fraction && !n.joined && !n.complete => Divide,
    added_fraction: n.fraction && n.joined => AddFraction,
    scaled_quotient: n.scale && n.quotient => Multiply,
    scale: n.scale && !n.quotient && n.descending => Scale,
    smaller: n.small && n.open => AddUnits,
);

struct Numeral {
    start: Span,
    value: Value,
    digits: bool,
    complete: bool,
    /// The factor of the next scale, and the sum of the groups before it.
    group: Fraction,
    total: Fraction,
    previous: Option<K>,
    multiple: Fraction,
    large: Option<Fraction>,
    /// Up to so many digits after a scale count its decimal parts.
    short: Option<i32>,
}

/// A part with its conjunction. The kind is missing for a suffix "and a half".
struct Part<'a> {
    word: WordAt<'a>,
    kind: Option<K>,
    value: Fraction,
    joined: bool,
    /// The numerator, if it is a word of its own.
    one: Option<Span>,
}

impl Numeral {
    fn begun(&self) -> bool {
        self.complete || self.previous.is_some()
    }
    fn facts(&self, part: &Part<'_>) -> NumeralFacts {
        let scale = matches!(
            part.kind,
            Some(K::Scale | K::Myriad | K::Dozen | K::Hundred)
        );
        let ones = part.value > integer(0) && part.value < integer(10);
        NumeralFacts {
            half: part.kind.is_none(),
            fraction: part.kind == Some(K::Fraction),
            scale,
            small: matches!(part.kind, Some(K::Unit | K::Ten | K::Hundreds)),
            joined: part.joined,
            begun: self.begun(),
            complete: self.complete,
            quotient: self.complete && matches!(self.value.node.kind, Expr::Binary(..)),
            descending: part.kind != Some(K::Scale)
                || self.large.as_ref().is_none_or(|large| *large > part.value),
            open: match self.previous {
                Some(K::Scale | K::Myriad | K::Hundred | K::Hundreds) => true,
                Some(K::Ten) => part.kind == Some(K::Unit) && ones,
                _ => !self.begun(),
            },
        }
    }
    /// A later scale multiplies the entire current group. Only groups
    /// already marked by a larger scale stay apart.
    fn half(&self) -> Fraction {
        let whole = if self.short.is_some()
            || matches!(self.previous, Some(K::Scale | K::Myriad | K::Dozen))
        {
            self.multiple.clone()
        } else {
            Fraction::one()
        };
        whole.checked_div(&integer(2)).unwrap_or_default()
    }
    fn scale(&mut self, kind: Option<K>, n: &Fraction) {
        let counted = self.complete || kind == Some(K::Myriad) && !self.total.is_zero();
        if self.group.is_zero() && !counted {
            self.group = Fraction::one()
        }
        let group = std::mem::take(&mut self.group).mul(n);
        match kind {
            Some(K::Myriad) => self.total = self.total.clone().mul(n).add(group),
            Some(K::Scale) => {
                self.total = self.total.clone().add(group);
                self.large = Some(n.clone())
            }
            _ => self.group = group,
        }
        self.multiple = n.clone();
    }
    /// Add a number below the last scale. After a scale that is short, the
    /// last digits count its decimal parts.
    fn add_units(&mut self, part: &Part<'_>, last: bool) {
        let n = part.value.clone();
        let width = if part.word.alt.number_word().is_some() {
            n.to_integer().to_string().len()
        } else {
            part.word.token.text.len()
        };
        let short = self.short.take().is_some_and(|d| width <= d as usize);
        let n = if short && last && !part.joined && part.kind == Some(K::Unit) {
            n.mul(&self.multiple)
                .checked_div(&integer(10).pow(width as i32))
                .unwrap_or_default()
        } else {
            n
        };
        self.group = self.group.clone().add(n);
    }
}

impl<'a> Reader<'a> {
    /// A catalogued name can start with a written quotient. Retain its exact
    /// numerator even when that numerator has a decimal part.
    fn named_quotient(&mut self) -> Option<Value> {
        let (first, slash, rhs) = (self.word()?, self.get(1)?, self.get(2)?);
        let unit = self.get(3).filter(|w| w.alt.unit.is_some())?;
        if slash.space || rhs.space || slash.token.text != "/" {
            return None;
        }
        let n = first.token.value()?.checked_div(rhs.token.value()?)?;
        let spelling = format!("{}/{}", first.token.text, rhs.token.text)
            .replace(self.query.locale.decimal_separator, ".");
        let name = format!("{spelling} {}", unit.token.text);
        self.parser.entries(&folded_key(&name)).next()?;
        let mut value = Value::number(n, first.token.span.union(rhs.token.span));
        if let Expr::Number(_, written) = &mut value.node.kind {
            *written = Some(spelling);
        }
        self.at = self.at.saturating_add(3);
        Some(value)
    }

    /// fraction := vulgar | digits "/" digits, without spaces
    fn fraction(&mut self) -> Result<Option<Value>> {
        let Some(first) = self.word() else {
            return Ok(None);
        };
        let (parts, span, length) = if let TokenKind::Fraction(a, b) = first.token.kind {
            let parts = (integer(i64::from(a)), integer(i64::from(b)));
            (parts, first.token.span, 1)
        } else if let (Some(x), Some(slash), Some(rhs)) =
            (first.token.value(), self.get(1), self.get(2))
            && slash.token.text == "/"
            && !slash.space
            && !rhs.space
            && let Some(y) = rhs.token.value()
            && x.is_integer()
            && y.is_integer()
        {
            let span = first.token.span.union(rhs.token.span);
            ((x.clone(), y.clone()), span, 3)
        } else {
            return Ok(None);
        };
        self.at = self.at.saturating_add(length);
        let (x, y) = (Value::number(parts.0, span), Value::number(parts.1, span));
        self.binary(Operator::Divide, x, y).map(Some)
    }

    /// A quotient in digits that another division, a power or a suffix
    /// continues is an operation of an expression and no single numeral.
    fn quotient_continues(&self) -> bool {
        let before = |n: usize| self.at.checked_sub(n).and_then(|i| self.words.get(i));
        let after = self.get(3);
        let measured = after.is_some_and(|w| w.alt.unit.is_some());
        let prefixed = before(1)
            .and_then(|w| self.parser.data.spellings.get(w.alt.unit?))
            .is_some_and(|u| u.written_before);
        let chained = before(1).is_some_and(|w| {
            let related = measured || after.is_some_and(|w| w.alt.has(|p| matches!(p, Infix(..))));
            w.token.text == "/" && (!w.space || !related)
                || w.token.text == "-"
                    && !measured
                    && before(2).is_some_and(|w| w.token.text == "/")
        });
        self.as_exponent
            || prefixed
            || chained
            || after.is_some_and(|w| {
                matches!(w.token.text.as_str(), "^" | "!")
                    || w.token.text == "/" && !w.space
                    || matches!(w.token.kind, TokenKind::Exponent(_))
                    || w.alt.has(|r| matches!(r, Percentage)) && !w.space
                    || w.alt.uses.iter().any(|s| {
                        matches!(
                            s,
                            Sense::Suffix(_)
                                | Sense::Scale(_)
                                | Sense::Constant(_)
                                | Sense::Function(_)
                        )
                    })
            })
    }

    /// The words of a numeral can have hyphens between them, as in
    /// `half-million`. If the next word does not continue it, the caller
    /// goes back and the sign keeps its meaning.
    fn skip_hyphen(&mut self) {
        if self.hyphen_at(0) {
            self.step()
        }
    }
    fn number_word_after(&self) -> Option<&'a NumberWord> {
        let next = if self.hyphen_at(1) { 2 } else { 1 };
        self.get(next)?.alt.number_word()
    }
    fn hyphen_at(&self, offset: usize) -> bool {
        let is_word = |w: WordAt<'_>| w.token.kind == TokenKind::Word;
        let before = self.at.saturating_add(offset).checked_sub(1);
        self.get(offset)
            .is_some_and(|w| !w.space && w.token.text == "-")
            && self
                .get(offset.saturating_add(1))
                .is_some_and(|w| !w.space && is_word(w))
            && before
                .and_then(|i| self.words.get(i))
                .is_some_and(|w| is_word(*w))
    }

    /// start := digits [ "and" ] fraction | fraction | digits | an implied one
    fn numeral_start(&mut self, words: bool) -> Result<Option<Numeral>> {
        let Some(first) = self.word() else {
            return Ok(None);
        };
        let span = first.token.span;
        let mixed = self.default(|r| matches!(r, MixedNumeral));
        let written = matches!(
            first.token.kind,
            TokenKind::Number(_) | TokenKind::Fraction(..)
        );
        let quotient = if !mixed {
            None
        } else if let Some(named) = self.named_quotient() {
            Some(named)
        } else if matches!(first.token.kind, TokenKind::Number(_)) && self.quotient_continues() {
            None
        } else {
            self.fraction()?
        };
        let mut value = if let Some(quotient) = quotient {
            quotient
        } else if let TokenKind::Number(n) = &first.token.kind {
            self.step();
            let digits = &first.token.text;
            let original = span
                .text(&self.query.text)
                .filter(|s| s.eq_ignore_ascii_case(digits))
                .unwrap_or(digits);
            let text = original.strip_suffix('.').unwrap_or(original);
            let number = Expr::Number(n.clone(), Some(text.to_owned()));
            let mut value = Value::new(number, span, Shape::default());
            value.decimal = text.contains('.');
            value
        } else {
            if self.has(|r| matches!(r, ImpliedOne)) {
                use K::*;
                if !self
                    .number_word_after()
                    .is_some_and(|n| matches!(n.kind, Hundred | Dozen | Scale | Myriad | Fraction))
                {
                    return Ok(None);
                }
                self.step();
                self.skip_hyphen();
            }
            if !words || self.word().and_then(|w| w.alt.number_word()).is_none() {
                return Ok(None);
            }
            Value::number(Fraction::one(), span)
        };
        // A word between a whole and a fraction can separate the two
        // operands of a question, even when it contributes no value.
        let whole = value.node.folded().is_some_and(|n| n.is_integer());
        if mixed && whole && !self.word().is_some_and(|w| w.skipped_word) {
            let saved = self.at;
            self.skip_role(|r| matches!(r, TargetList));
            let proper = self.word().is_some_and(|w| {
                let below = self.get(2).and_then(|w| w.token.value());
                w.token
                    .value()
                    .is_none_or(|x| below.is_some_and(|y| x < y || y.is_zero()))
            });
            if proper && let Some(part) = self.fraction()? {
                value = self.binary(Operator::Add, value, part)?;
            } else {
                self.at = saved
            }
        }
        Ok(Some(Numeral {
            start: span,
            group: value.node.folded().filter(|_| written).unwrap_or_default(),
            value,
            digits: first.token.value().is_some(),
            complete: written,
            total: Fraction::zero(),
            previous: None,
            multiple: Fraction::one(),
            large: None,
            short: None,
        }))
    }

    /// part := [ "and" ] ( half | [ one ] fraction | scale | number ), with
    /// a hyphen between any two words
    fn numeral_part(&mut self, n: &Numeral) -> Option<Part<'a>> {
        self.skip_hyphen();
        let joined = self.has(|r| matches!(r, TargetList));
        if joined {
            self.step();
            self.skip_hyphen();
        }
        let part = |word, kind, value| Part {
            word,
            kind,
            value,
            joined,
            one: None,
        };
        let word = self.word()?;
        if n.begun() && self.has(|p| matches!(p, PartSuffix)) {
            self.step();
            return Some(part(word, None, Fraction::zero()));
        }
        // The numerator of the fraction can be a word of its own.
        let one = joined
            && word.alt.number_word().is_some_and(|n| n.value.is_one())
            && self
                .number_word_after()
                .is_some_and(|n| n.kind == K::Fraction);
        let article = self.has(|r| matches!(r, ImpliedOne));
        let ratio = matches!(n.value.node.kind, Expr::Binary(Operator::Divide, ..));
        if (one || article) && !joined && !ratio {
            return None;
        }
        if one || article {
            self.step();
            self.skip_hyphen();
        }
        let w = self.word()?;
        self.step();
        if let Some(number) = w.alt.number_word() {
            let mut part = part(w, Some(number.kind), number.value.clone());
            part.one = one.then_some(word.token.span);
            return Some(part);
        }
        let digits = w.token.value().filter(|digits| {
            n.digits
                && !joined
                // An ending closes the numeral before it.
                && !w.skipped_word
                && matches!(n.previous, Some(K::Scale | K::Hundred | K::Myriad))
                && *digits < &n.multiple
        })?;
        Some(part(w, Some(K::Unit), digits.clone()))
    }

    /// The scale can be the final part of a name of several words.
    fn short_digits(&self, part: &Part<'_>) -> Option<i32> {
        let role = |sense: &Sense| match sense {
            Sense::Role(ShortDigits, digits) => *digits,
            _ => None,
        };
        part.word.alt.uses.iter().find_map(role).or_else(|| {
            let (_, last) = part.word.token.text.rsplit_once(' ')?;
            let names = self.parser.words.get(&folded_key(last))?;
            names.iter().find_map(|name| role(&name.sense))
        })
    }

    fn continue_numeral(
        &mut self,
        n: &mut Numeral,
        part: &Part<'_>,
        action: NumeralAction,
    ) -> Result<()> {
        use NumeralAction::*;
        let word = part.word.token.span;
        match action {
            AddHalf => n.group = n.group.clone().add(n.half()),
            Divide | AddFraction => {
                let start = part.one.unwrap_or(word);
                let mut span = if part.joined { start } else { n.start }.union(word);
                if self.has(|r| matches!(r, ImpliedOne)) {
                    span = span.union(self.span())
                }
                let numerator = if part.joined {
                    n.multiple.clone()
                } else if n.previous.is_some() {
                    n.group.clone()
                } else {
                    Fraction::one()
                };
                let ratio = self.binary(
                    Operator::Divide,
                    Value::number(numerator, span),
                    Value::number(part.value.clone(), span),
                )?;
                n.value = if part.joined {
                    self.penalty = self.penalty.saturating_sub(weights::NUMERAL_GROUP);
                    self.binary(Operator::Add, n.value.clone(), ratio)?
                } else {
                    ratio
                };
                n.group = n.value.node.folded().unwrap_or_default();
                n.complete = true;
                n.previous = part.kind;
                return Ok(());
            }
            Multiply => {
                let scale = Value::number(part.value.clone(), word);
                n.value = self.binary(Operator::Multiply, n.value.clone(), scale)?;
                return Ok(());
            }
            Scale => {
                if n.group.numer().bits().max(part.value.numer().bits()) > 33000 {
                    return Err(error(Reason::TooComplex, self.from(n.start)));
                }
                n.scale(part.kind, &part.value);
                n.short = self.short_digits(part);
            }
            AddUnits => {
                let last = self.word().and_then(|w| w.alt.number_word()).is_none();
                n.add_units(part, last);
                if part.kind == Some(K::Hundreds) {
                    n.multiple = integer(100);
                    n.short = self.short_digits(part);
                }
            }
        }
        if part.kind.is_some() {
            n.previous = part.kind;
            n.complete = false;
        }
        n.value = Value::number(n.group.clone().add(&n.total), self.from(n.start));
        Ok(())
    }

    /// number := numeral [ point digit { digit } ] [ suffix ]
    pub fn read_number(&mut self) -> Result<Option<Value>> {
        let words = self.default(|r| matches!(r, WrittenNumeral));
        let Some(mut numeral) = self.numeral_start(words)? else {
            return Ok(None);
        };
        loop {
            let end = self.at;
            let part = self.numeral_part(&numeral).filter(|_| words);
            let Some((part, action)) = part.and_then(|part| {
                let action = decide(NUMERAL, &numeral.facts(&part)).ok()??;
                Some((part, action))
            }) else {
                self.at = end;
                break;
            };
            self.continue_numeral(&mut numeral, &part, action)?;
            if matches!(action, NumeralAction::Multiply) {
                break;
            }
        }
        let value = self.decimal_words(numeral.value, numeral.start)?;
        match self.word().and_then(|w| w.alt.scale()) {
            Some(suffix) => self.number_suffix(value, suffix, numeral.start).map(Some),
            None => Ok(Some(value)),
        }
    }

    fn decimal_words(&mut self, value: Value, start: Span) -> Result<Value> {
        let whole = self.at;
        self.skip_hyphen();
        if !self.has(|r| matches!(r, DecimalMark)) {
            self.at = whole;
            return Ok(value);
        }
        let point = self.span();
        self.step();
        let mut digits = String::from("0.");
        loop {
            let end = self.at;
            self.skip_hyphen();
            let digit = self.word().and_then(|w| w.alt.number_word());
            let Some(n) = digit.filter(|n| n.value < integer(10)) else {
                self.at = end;
                break;
            };
            digits.push_str(&n.value.to_integer().to_string());
            self.step()
        }
        if digits.len() == 2 {
            return Err(error(Reason::Syntax, point));
        }
        let extra = decimal(&digits).map_err(|_| error(Reason::InvalidNumber, point))?;
        let sum = value.node.folded().unwrap_or_default().add(extra);
        let mut value = Value::number(sum, self.from(start));
        value.decimal = true;
        Ok(value)
    }

    fn number_suffix(&mut self, value: Value, suffix: &NumberSuffix, start: Span) -> Result<Value> {
        let next = self
            .get(1)
            .filter(|n| {
                let senses = self.parser.words.get(&folded_key(&n.token.text));
                !senses.is_some_and(|s| s.iter().any(|w| matches!(w.sense, Sense::Role(..))))
            })
            .and_then(|n| self.parser.data.spellings.get(n.alt.unit?))
            .is_some_and(|unit| unit.written_after);
        let prefix = self
            .at
            .checked_sub(2)
            .and_then(|i| self.parser.data.spellings.get(self.words.get(i)?.alt.unit?))
            .is_some_and(|u| u.written_before);
        let alone = suffix.stands_alone && self.is(&suffix.text);
        // Keep the distinction between conventional and alternative
        // spellings, but always read the suffix. Only complete readings can
        // decide which spelling to use.
        if !(alone || next || prefix) || next && !prefix && self.suffix_converts(suffix, alone) {
            self.alternate_suffixes = self.alternate_suffixes.saturating_add(1);
        } else if !prefix
            && self.names_unit(suffix)
            && (!alone || next && self.word().is_some_and(|w| w.space))
        {
            self.penalty = self.penalty.saturating_add(weights::SCALE_COLLISION)
        }
        self.step();
        // A number outside the folding limit still has its full value
        // in the expression. Leave its multiplication to evaluation.
        if let Some(n) = value.node.folded() {
            Ok(Value::number(n.mul(&suffix.factor), self.from(start)))
        } else {
            let factor = Value::number(suffix.factor.clone(), self.previous());
            self.binary(Operator::Multiply, value, factor)
        }
    }

    fn suffix_language(&self) -> Option<&String> {
        self.parser
            .active_languages
            .get(self.word()?.alt.scale_language?)
    }

    /// Whether the suffix is also a unit in its own language.
    fn names_unit(&self, suffix: &NumberSuffix) -> bool {
        self.parser
            .entries(&folded_key(&suffix.text))
            .any(|(_, unit)| {
                unit.language.is_none() || unit.language.as_ref() == self.suffix_language()
            })
    }

    /// Whether the suffix can be a unit that converts to the following one.
    fn suffix_converts(&self, suffix: &NumberSuffix, alone: bool) -> bool {
        let (Some(word), Some(target)) = (self.word(), self.get(1)) else {
            return false;
        };
        let ends = self.get(2).is_none_or(|n| {
            (n.space || n.token.value().is_none())
                && !matches!(n.token.kind, TokenKind::Exponent(_))
                && n.token.text != "^"
                && !(n.token.text == "/" && self.get(3).is_some_and(|w| w.token.value().is_some()))
        });
        let (name, targets) = (folded_key(&suffix.text), folded_key(&target.token.text));
        if !ends || alone && targets == name {
            return false;
        }
        let language = self.suffix_language();
        // A spelling can express a conversion in one language and scale a
        // number in another.
        let known = |u: &UnitSpelling| {
            u.language.as_ref().is_none_or(|l| {
                language == Some(l)
                    || u.text.to_lowercase() == word.token.text.to_lowercase()
                        && word.alt.languages.contains(l)
            })
        };
        let dimensions = |u: &UnitSpelling| {
            let factors = u.reading.factors.iter();
            let dimension = |id| self.parser.data.units.get(id).map(|e| &e.dimension);
            factors
                .map(|(id, n)| (dimension(id), *n))
                .collect::<Vec<_>>()
        };
        self.parser.entries(&name).any(|(_, old)| {
            old.written_after
                && !old.exact_alternative
                && !old.part
                && known(old)
                && self.parser.entries(&targets).any(|(_, unit)| {
                    unit.written_after
                        && !unit.part
                        && (!alone || old.reading != unit.reading)
                        && dimensions(old) == dimensions(unit)
                })
        })
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// A part is of one class, and every combination of the other facts
    /// selects one row at most.
    #[test]
    fn rows_never_compete() {
        for class in 0..4 {
            for bits in 0..64u32 {
                let bit = |n: u32| bits >> n & 1 == 1;
                let facts = NumeralFacts {
                    half: class == 0,
                    fraction: class == 1,
                    scale: class == 2,
                    small: class == 3,
                    joined: bit(0),
                    begun: bit(1),
                    complete: bit(2),
                    quotient: bit(3),
                    descending: bit(4),
                    open: bit(5),
                };
                assert!(decide(NUMERAL, &facts).is_ok(), "{facts:?}");
            }
        }
    }
}
