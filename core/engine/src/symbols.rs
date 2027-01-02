//! Writes the units of a query with the symbols of the first query language, as
//! people type them on its keyboard. Everything else in the text stays.
use crate::{Engine, Request, preferences::usual, session::target_units};
use std::collections::BTreeMap;
use unitcast_catalog::{Factor, Language};
use unitcast_number::{Fraction, One};
use unitcast_parser::{Expr, Span, Tree, UnitFactor, UnitPlace, is_part_of_word};

const EXPONENTS: &str = "⁻⁰¹²³⁴⁵⁶⁷⁸⁹";
const TYPED_EXPONENTS: &str = "-0123456789";

impl Engine {
    /// The text with the symbols that the buttons have in the first query
    /// language. Each unit gets its symbol, or its name if the symbol would
    /// mean something else there or cannot be typed. In the second case, a
    /// shorter spelling stays if the name is in the same letters.
    pub fn in_own_symbols(&self, text: &str, r: &Request) -> String {
        std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| self.replaced(text, r)))
            .ok()
            .flatten()
            .unwrap_or_else(|| text.to_owned())
    }

    fn replaced(&self, text: &str, r: &Request) -> Option<String> {
        let (mut q, _) = self.settings(text, r);
        let parsed = self.parser.parse(&q).ok()?;
        let places = self.replacements(text, &amounts(&parsed.tree));
        let mut chosen = BTreeMap::new();
        for is_symbol in [true, false] {
            // A word can become clear only when its neighbours are replaced.
            loop {
                let before = chosen.len();
                for (span, [symbol, name]) in &places {
                    let word = if is_symbol { symbol } else { name };
                    let Some(word) = word.as_ref().filter(|_| !chosen.contains_key(span)) else {
                        continue;
                    };
                    chosen.insert(*span, word);
                    q.text = with_words(text, &chosen)?;
                    let same = self.parser.parse(&q);
                    if !same.is_ok_and(|p| p.tree.same_meaning(&parsed.tree)) {
                        chosen.remove(span);
                    }
                }
                if chosen.len() == before {
                    break;
                }
            }
        }
        with_words(text, &chosen)
    }

    /// The symbol and the name for each part of the text that is a unit.
    fn replacements(
        &self,
        text: &str,
        units: &[(&[UnitFactor], Option<&Fraction>)],
    ) -> BTreeMap<Span, [Option<String>; 2]> {
        let language = self.typed();
        let mut result = BTreeMap::new();
        for (unit, number) in units {
            // A whole unit may have a symbol, and one word may stand for
            // several factors, such as `km/h`.
            let is_known = language
                .shown_as(&usual(&self.catalog, &powers(*unit, false)))
                .is_some();
            let whole = unit.iter().map(|f| f.span).reduce(Span::union);
            let mut parts = BTreeMap::<Span, Vec<&UnitFactor>>::new();
            for factor in *unit {
                let span = whole.filter(|_| is_known).unwrap_or(factor.span);
                parts.entry(span).or_default().push(factor);
            }
            for (mut span, factors) in parts {
                // Signs such as ° do not belong to a language.
                let is_word = span
                    .text(text)
                    .is_some_and(|t| t.contains(char::is_alphabetic));
                if !is_word || !factors.iter().all(|f| f.count.is_one()) {
                    continue;
                }
                let exponent = exponent_after(text, span);
                if is_known {
                    span.end = exponent.end;
                }
                let keeps_exponent = !is_known && exponent.end > exponent.start;
                let is_divisor = factors.iter().all(|f| f.exponent < 0);
                let place = if is_divisor {
                    UnitPlace::Each
                } else {
                    UnitPlace::After(*number)
                };
                let powers = powers(factors, is_divisor);
                let mut words = [true, false].map(|symbol| {
                    let word = self.unit_text(language, &powers, place, symbol);
                    typed(
                        language,
                        if keeps_exponent {
                            word.trim_end_matches(|c| EXPONENTS.contains(c))
                        } else {
                            &word
                        },
                    )
                });
                let written = span.text(text).unwrap_or_default();
                let [symbol, name] = &mut words;
                if symbol.is_none() && name.as_ref().is_some_and(|name| is_harder(name, written)) {
                    *name = None;
                }
                if !symbol.as_ref().is_some_and(|s| only_adds(s, written)) {
                    result.insert(span, words);
                }
            }
        }
        result
    }
}

fn with_words(text: &str, words: &BTreeMap<Span, &String>) -> Option<String> {
    let letters = text.encode_utf16().collect::<Vec<_>>();
    let (mut new, mut end) = (vec![], 0);
    for (span, word) in words {
        new.extend_from_slice(letters.get(end..span.start)?);
        new.extend(word.encode_utf16());
        end = span.end;
    }
    new.extend_from_slice(letters.get(end..)?);
    String::from_utf16(&new).ok()
}

/// The written power of the unit at `span`, such as `2`, `²` or `^-2`.
fn exponent_after(text: &str, span: Span) -> Span {
    let end = text.encode_utf16().count();
    let rest = Span {
        start: span.end,
        end,
    }
    .text(text)
    .unwrap_or_default();
    let digits = rest.strip_prefix('^').unwrap_or(rest);
    let digits = digits
        .strip_prefix('-')
        .filter(|_| digits.len() < rest.len())
        .unwrap_or(digits);
    let after = digits.trim_start_matches(|c: char| c.is_ascii_digit() || EXPONENTS.contains(c));
    let length = if after.len() < digits.len() {
        rest.encode_utf16()
            .count()
            .saturating_sub(after.encode_utf16().count())
    } else {
        0
    };
    Span {
        start: span.end,
        end: span.end.saturating_add(length),
    }
}

/// The spelling without the characters that keyboards do not have: `m2` for `m²`.
/// `None` if it has letters that the language does not use, such as Ω.
fn typed(language: &Language, spelling: &str) -> Option<String> {
    let mut result = String::new();
    for c in spelling.chars() {
        let exponent = EXPONENTS
            .chars()
            .position(|e| e == c)
            .and_then(|index| TYPED_EXPONENTS.chars().nth(index));
        match c {
            '״' => result.push('"'),
            '׳' | '’' | '‘' => result.push('\''),
            '⋅' | '·' => result.push('*'),
            _ if c.is_ascii() => result.push(c),
            _ if exponent.is_some() => result.extend(exponent),
            _ if c.is_alphabetic() && !language.has_letter(c) => return None,
            _ if is_part_of_word(c) => result.push(c),
            _ => {}
        }
    }
    (!result.is_empty()).then_some(result)
}

/// Whether the name is longer than what is there, in the same letters. Somebody
/// who writes names in another script would have to change the keyboard for it.
fn is_harder(name: &str, written: &str) -> bool {
    written.is_ascii()
        && name.contains(|c: char| c.is_ascii_alphabetic())
        && name.chars().count() > written.chars().count()
}

/// Whether the word is the written one with more words or spaces, such as
/// `US gal` for `gal`. Then the written one is the shorter text.
fn only_adds(word: &str, written: &str) -> bool {
    let written = written.split_whitespace().collect::<String>();
    let parts = word.split_whitespace().collect::<Vec<_>>();
    (0..parts.len()).any(|start| {
        let mut joined = String::new();
        parts.iter().skip(start).any(|part| {
            joined.push_str(part);
            joined == written
        })
    })
}

fn powers<'a>(unit: impl IntoIterator<Item = &'a UnitFactor>, is_divisor: bool) -> Vec<Factor> {
    unit.into_iter()
        .map(|f| {
            let inverse = f.exponent.saturating_neg();
            (f.id.clone(), if is_divisor { inverse } else { f.exponent })
        })
        .collect()
}

/// The units of the query, each with the number before it.
fn amounts(tree: &Tree) -> Vec<(&[UnitFactor], Option<&Fraction>)> {
    let mut units = target_units(tree).map(|u| (u, None)).collect::<Vec<_>>();
    let mut rest = vec![&tree.value];
    while let Some(node) = rest.pop() {
        if let Expr::Quantity(n, u) | Expr::PerUnit(n, u) = &node.kind {
            let number = match &n.kind {
                Expr::Number(n, _) => Some(n),
                _ => None,
            };
            units.push((u.as_slice(), number));
        }
        rest.extend(node.parts());
    }
    units
}
