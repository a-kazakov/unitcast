use crate::weights;
use crate::{
    algebra::*,
    grammar::{Reader, WordAt},
    lexicon::Sense,
    search::Result,
    *,
};
use NumberWordKind as K;
use Production::*;
use std::ops::{Add, Mul};
use unitcast_number::{CheckedDiv, One, Zero, decimal, integer};

impl Reader<'_> {
    fn fraction(&mut self, mixed: bool) -> Result<Option<Value>> {
        let Some(first) = self.word() else {
            return Ok(None);
        };
        let span = first.token.span;
        if let TokenKind::Fraction(a, b) = first.token.kind {
            self.step();
            return self
                .binary(
                    Operator::Divide,
                    Value::number(integer(i64::from(a)), span),
                    Value::number(integer(i64::from(b)), span),
                )
                .map(Some);
        }
        let (Some(x), Some(slash), Some(rhs)) = (first.token.value(), self.get(1), self.get(2))
        else {
            return Ok(None);
        };
        // A catalogued name can start with a written quotient. Retain
        // its exact numerator even when that numerator has a decimal part.
        if !mixed
            && !slash.space
            && !rhs.space
            && slash.token.text == "/"
            && let Some(unit) = self.get(3).filter(|w| w.alt.unit.is_some())
            && let Some(y) = rhs.token.value()
            && let Some(n) = x.checked_div(y)
        {
            let spelling = format!("{}/{}", first.token.text, rhs.token.text)
                .replace(self.query.locale.decimal_separator, ".");
            let name = format!("{spelling} {}", unit.token.text);
            if self.parser.entries(&folded_key(&name)).next().is_some() {
                let mut value = Value::number(n, span.union(rhs.token.span));
                if let Expr::Number(_, written) = &mut value.node.kind {
                    *written = Some(spelling);
                }
                self.at = self.at.saturating_add(3);
                return Ok(Some(value));
            }
        }
        if !x.is_integer() || slash.space || rhs.space || slash.token.text != "/" {
            return Ok(None);
        }
        let Some(y) = rhs.token.value().filter(|n| n.is_integer()) else {
            return Ok(None);
        };
        if mixed && !y.is_zero() && x >= y {
            return Ok(None);
        }
        if !mixed {
            if self.as_exponent
                || self
                    .at
                    .checked_sub(1)
                    .and_then(|i| self.words.get(i))
                    .is_some_and(|w| {
                        w.alt
                            .unit
                            .and_then(|i| self.parser.data.spellings.get(i))
                            .is_some_and(|u| u.written_before)
                    })
            {
                return Ok(None);
            }
            let chained = self
                .at
                .checked_sub(1)
                .and_then(|i| self.words.get(i))
                .is_some_and(|prev| {
                    prev.token.text == "/"
                        && (!prev.space
                            || !self.get(3).is_some_and(|w| {
                                w.alt.unit.is_some() || w.alt.has(|p| matches!(p, Infix(..)))
                            }))
                        || !self.get(3).is_some_and(|w| w.alt.unit.is_some())
                            && prev.token.text == "-"
                            && self.at >= 2
                            && self
                                .words
                                .get(self.at.saturating_sub(2))
                                .is_some_and(|t| t.token.text == "/")
                });
            let blocked = self.get(3).is_some_and(|next| {
                matches!(next.token.text.as_str(), "^" | "!")
                    || next.token.text == "/" && !next.space
                    || matches!(next.token.kind, TokenKind::Exponent(_))
                    || next
                        .alt
                        .uses
                        .iter()
                        .any(|s| matches!(s, Sense::Suffix(_) | Sense::Scale(_)))
                    || next.alt.has(|r| matches!(r, Percentage)) && !next.space
                    || next
                        .alt
                        .uses
                        .iter()
                        .any(|s| matches!(s, Sense::Constant(_) | Sense::Function(_)))
            });
            if chained || blocked {
                return Ok(None);
            }
        }
        self.at = self.at.saturating_add(3);
        self.binary(
            Operator::Divide,
            Value::number(x.clone(), span.union(rhs.token.span)),
            Value::number(y.clone(), span.union(rhs.token.span)),
        )
        .map(Some)
    }
    /// A numeral can have hyphens between its words, as in `half-million`. If the next word does not continue it, the
    /// caller goes back and the sign keeps its meaning.
    fn skip_hyphen(&mut self) {
        if self.hyphen_at(0) {
            self.step()
        }
    }
    /// The distance to the next word of a numeral, across a hyphen.
    fn next_word(&self) -> usize {
        if self.hyphen_at(1) { 2 } else { 1 }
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
    pub fn read_number(&mut self) -> Result<Option<Value>> {
        let Some(first) = self.word() else {
            return Ok(None);
        };
        let span = first.token.span;
        let mixed = self.default(|r| matches!(r, MixedNumeral));
        let words = self.default(|r| matches!(r, WrittenNumeral));
        let leading = self.has(|r| matches!(r, ImpliedOne));
        if leading {
            if !self
                .get(self.next_word())
                .and_then(|w| w.alt.number_word())
                .is_some_and(|n| {
                    matches!(
                        n.kind,
                        K::Hundred | K::Dozen | K::Scale | K::Myriad | K::Fraction
                    )
                })
            {
                return Ok(None);
            }
            self.step();
            self.skip_hyphen();
        }
        let mut value = if mixed && let Some(v) = self.fraction(false)? {
            v
        } else if let TokenKind::Number(n) = &first.token.kind {
            self.step();
            let digits = &first.token.text;
            let original = span
                .text(&self.query.text)
                .filter(|s| s.eq_ignore_ascii_case(digits))
                .unwrap_or(digits);
            let written = original.strip_suffix('.').unwrap_or(original);
            let mut value = Value::new(
                Expr::Number(n.clone(), Some(written.to_owned())),
                span,
                Shape::default(),
            );
            value.decimal = written.contains('.');
            value
        } else if !words || self.word().and_then(|w| w.alt.number_word()).is_none() {
            return Ok(None);
        } else {
            Value::number(Fraction::one(), span)
        };
        let mut standalone = matches!(
            first.token.kind,
            TokenKind::Number(_) | TokenKind::Fraction(..)
        );
        let mut group = value.node.folded().unwrap_or_default();
        let mut total = Fraction::zero();
        let mut previous = None;
        let mut last_multiple = Fraction::one();
        let mut last_large = None;
        let mut short = None;
        // A word between a whole and a fraction can separate the two
        // operands of a question, even when it contributes no value.
        if mixed && group.is_integer() && !self.word().is_some_and(|w| w.skipped_word) {
            let saved = self.at;
            if self.has(|r| matches!(r, TargetList)) {
                self.step()
            }
            if let Some(part) = self.fraction(true)? {
                value = self.binary(Operator::Add, value, part)?;
                group = value.node.folded().unwrap_or_default()
            } else {
                self.at = saved
            }
        }
        loop {
            if !words {
                break;
            }
            let saved = self.at;
            if previous == Some(K::Ten) && self.is("-") && !self.word().is_some_and(|w| w.space) {
                self.step()
            }
            self.skip_hyphen();
            let conjunction = self.has(|r| matches!(r, TargetList));
            if conjunction {
                self.step();
                self.skip_hyphen();
            }
            if self.has(|p| matches!(p, PartSuffix)) && (standalone || previous.is_some()) {
                self.step();
                // A later scale multiplies the entire current group.
                // Only groups already marked by a larger scale stay apart.
                let reference = if short.is_some()
                    || matches!(previous, Some(K::Scale | K::Myriad | K::Dozen))
                {
                    &last_multiple
                } else {
                    &Fraction::one()
                };
                let half = reference.checked_div(&integer(2)).unwrap_or_default();
                group = group.add(half);
                value = Value::number(group.clone().add(&total), self.from(span));
                continue;
            }
            // The numerator of the fraction can be a word of its own.
            let numerator = self.word().filter(|w| {
                conjunction
                    && w.alt.number_word().is_some_and(|n| n.value.is_one())
                    && self
                        .get(self.next_word())
                        .and_then(|w| w.alt.number_word())
                        .is_some_and(|n| n.kind == K::Fraction)
            });
            let article = self.has(|r| matches!(r, ImpliedOne)) || numerator.is_some();
            if article {
                self.step();
                self.skip_hyphen();
            }
            let written_one = numerator.map(|w| w.token.span);
            let Some(w) = self.word() else {
                self.at = saved;
                break;
            };
            let word = w.alt.number_word();
            let (kind, n) = if let Some(n) = word {
                (n.kind, n.value.clone())
            } else if let Some(digits) = w.token.value()
                && first.token.value().is_some()
                && matches!(previous, Some(K::Scale | K::Hundred | K::Myriad))
                && !conjunction
                // An ending closes the numeral before it.
                && !w.skipped_word
                && digits < &last_multiple
            {
                (K::Unit, digits.clone())
            } else {
                self.at = saved;
                break;
            };
            let scale = matches!(kind, K::Scale | K::Myriad | K::Dozen | K::Hundred);
            if article
                && !conjunction
                && !matches!(value.node.kind, Expr::Binary(Operator::Divide, ..))
            {
                self.at = saved;
                break;
            }
            if kind == K::Fraction {
                if standalone && !conjunction {
                    self.at = saved;
                    break;
                }
                if conjunction {
                    self.penalty = self.penalty.saturating_sub(weights::NUMERAL_GROUP);
                }
                self.step();
                let numerator = if conjunction {
                    last_multiple.clone()
                } else if previous.is_some() || standalone {
                    group.clone()
                } else {
                    Fraction::one()
                };
                let mut range = if conjunction {
                    written_one.map_or(w.token.span, |one| one.union(w.token.span))
                } else {
                    span.union(w.token.span)
                };
                if self.has(|r| matches!(r, ImpliedOne)) {
                    range = range.union(self.span())
                }
                let ratio = self.binary(
                    Operator::Divide,
                    Value::number(numerator, range),
                    Value::number(n, range),
                )?;
                value = if conjunction {
                    self.binary(Operator::Add, value, ratio)?
                } else {
                    ratio
                };
                group = value.node.folded().unwrap_or_default();
                standalone = true;
                previous = Some(kind);
                continue;
            }
            if scale {
                if kind == K::Scale && last_large.as_ref().is_some_and(|v| v <= &n) {
                    self.at = saved;
                    break;
                }
                if standalone && matches!(value.node.kind, Expr::Binary(..)) {
                    self.step();
                    value =
                        self.binary(Operator::Multiply, value, Value::number(n, w.token.span))?;
                    break;
                }
                if previous.is_none() && !standalone
                    || group.is_zero() && !standalone && (kind != K::Myriad || total.is_zero())
                {
                    group = Fraction::one()
                }
                if group.numer().bits() > 33000 || n.numer().bits() > 33000 {
                    return Err(error(Reason::TooComplex, self.from(span)));
                }
                group = group.mul(&n);
                if kind == K::Myriad {
                    total = total.mul(&n).add(&group);
                    group = Fraction::zero()
                } else if kind == K::Scale {
                    total = total.add(&group);
                    group = Fraction::zero();
                    last_large = Some(n.clone())
                }
                last_multiple = n;
                short = w
                    .alt
                    .roles()
                    .find_map(|(r, v)| if matches!(r, ShortDigits) { v } else { None });
            } else if previous.is_none() && !standalone {
                group = n
            } else if matches!(
                previous,
                Some(K::Scale | K::Myriad | K::Hundred | K::Hundreds)
            ) || previous == Some(K::Ten)
                && kind == K::Unit
                && n > integer(0)
                && n < integer(10)
            {
                let width = if word.is_some() {
                    n.to_integer().to_string().len()
                } else {
                    w.token.text.len()
                };
                let followed = self.get(1).and_then(|w| w.alt.number_word()).is_some();
                let trailing = short.take().is_some_and(|digits| width <= digits as usize);
                let add = if trailing && !conjunction && !followed && kind == K::Unit {
                    n.mul(&last_multiple)
                        .checked_div(&integer(10).pow(width as i32))
                        .unwrap_or_default()
                } else {
                    n
                };
                group = group.add(add)
            } else {
                self.at = saved;
                break;
            }
            if kind == K::Hundreds {
                last_multiple = integer(100);
                // The scale can be the final part of a multiword number.
                short = w
                    .alt
                    .roles()
                    .find_map(|(r, v)| if matches!(r, ShortDigits) { v } else { None })
                    .or_else(|| {
                        let (_, suffix) = w.token.text.rsplit_once(' ')?;
                        self.parser
                            .words
                            .get(&folded_key(suffix))?
                            .iter()
                            .find_map(|name| {
                                if let Sense::Role(ShortDigits, places) = name.sense {
                                    places
                                } else {
                                    None
                                }
                            })
                    });
            }
            self.step();
            previous = Some(kind);
            standalone = false;
            value = Value::number(group.clone().add(&total), self.from(span));
        }
        let whole = self.at;
        self.skip_hyphen();
        if !self.has(|r| matches!(r, DecimalMark)) {
            self.at = whole;
        } else {
            let point = self.span();
            self.step();
            let mut digits = String::from("0.");
            loop {
                let end = self.at;
                self.skip_hyphen();
                let Some(n) = self
                    .word()
                    .and_then(|w| w.alt.number_word())
                    .filter(|n| n.value < integer(10))
                else {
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
            value = Value::number(
                value.node.folded().unwrap_or_default().add(extra),
                self.from(span),
            );
            value.decimal = true;
        }
        if let Some(suffix) = self.word().and_then(|w| w.alt.scale()) {
            let next = self
                .get(1)
                .filter(|n| {
                    !self
                        .parser
                        .words
                        .get(&folded_key(&n.token.text))
                        .is_some_and(|s| s.iter().any(|w| matches!(w.sense, Sense::Role(..))))
                })
                .and_then(|n| n.alt.unit)
                .and_then(|i| self.parser.data.spellings.get(i))
                .is_some_and(|unit| unit.written_after);
            let prefix = self
                .at
                .checked_sub(2)
                .and_then(|i| self.words.get(i))
                .is_some_and(|n| {
                    n.alt
                        .unit
                        .and_then(|i| self.parser.data.spellings.get(i))
                        .is_some_and(|u| u.written_before)
                });
            let language = self
                .word()
                .and_then(|w| w.alt.scale_language)
                .and_then(|i| self.parser.active_languages.get(i));
            let alone = suffix.stands_alone && self.is(&suffix.text);
            let conversion = next
                && !prefix
                && self.get(2).is_none_or(|n| {
                    (n.space || n.token.value().is_none())
                        && !matches!(n.token.kind, TokenKind::Exponent(_))
                        && n.token.text != "^"
                        && !(n.token.text == "/"
                            && self.get(3).is_some_and(|w| w.token.value().is_some()))
                })
                && self.get(1).is_some_and(|target| {
                    let targets = folded_key(&target.token.text);
                    let dims = |u: &UnitSpelling| {
                        u.reading
                            .factors
                            .iter()
                            .map(|(id, n)| {
                                (self.parser.data.units.get(id).map(|e| &e.dimension), *n)
                            })
                            .collect::<Vec<_>>()
                    };
                    if alone && targets == folded_key(&suffix.text) {
                        return false;
                    }
                    self.parser
                        .entries(&folded_key(&suffix.text))
                        .any(|(_, old)| {
                            old.written_after
                                && !old.exact_alternative
                                && old.language.as_ref().is_none_or(|l| {
                                    // A spelling can express a conversion in one
                                    // language and scale a number in another.
                                    language == Some(l)
                                        || self.word().is_some_and(|word| {
                                            old.text.to_lowercase()
                                                == word.token.text.to_lowercase()
                                                && word.alt.languages.contains(l)
                                        })
                                })
                                && !old.part
                                && self.parser.entries(&targets).any(|(_, unit)| {
                                    unit.written_after
                                        && !unit.part
                                        && (!alone || old.reading != unit.reading)
                                        && dims(old) == dims(unit)
                                })
                        })
                });
            // Keep the existing distinction between conventional and
            // alternative spellings, but always read the suffix. Only
            // complete readings can decide which spelling to use.
            if conversion || !(alone || next || prefix) {
                self.alternate_suffixes = self.alternate_suffixes.saturating_add(1);
            } else if !prefix
                && self
                    .parser
                    .entries(&folded_key(&suffix.text))
                    .any(|(_, entry)| entry.language.as_ref().is_none_or(|l| language == Some(l)))
                && (!alone || next && self.word().is_some_and(|w| w.space))
            {
                self.penalty = self.penalty.saturating_add(weights::SCALE_COLLISION)
            }
            self.step();
            // A number outside the folding limit still has its full value
            // in the expression. Leave its multiplication to evaluation.
            value = if let Some(n) = value.node.folded() {
                Value::number(n.mul(&suffix.factor), self.from(span))
            } else {
                self.binary(
                    Operator::Multiply,
                    value,
                    Value::number(suffix.factor.clone(), self.previous()),
                )?
            };
        }
        Ok(Some(value))
    }
}
