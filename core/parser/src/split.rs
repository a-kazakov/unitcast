use crate::{lexicon::Sense, tokens::is_letter, *};
use std::collections::{BTreeMap, BTreeSet};
use unicode_normalization::char::is_combining_mark;

fn dense(c: char) -> bool {
    matches!(c as u32,0xe00..=0xeff|0x1000..=0x109f|0x1780..=0x17ff|0x3040..=0x30ff|0x3400..=0x9fff|0xf900..=0xfaff|0x20000..=0x323af)
}
impl Parser {
    /// A literal is already a whole word. Splitting its final letter
    /// as an inflection can produce a unit and a connector.
    pub(crate) fn roman_literal(&self, name: &str) -> Option<u32> {
        if name.len() > 1
            && self
                .defaults
                .iter()
                .any(|p| matches!(p, Production::RomanLiteral))
        {
            unitcast_number::roman::decode(name)
        } else {
            None
        }
    }
    pub(crate) fn split(&self, q: &Query, tokens: &[Token]) -> Result<Vec<Token>, ParseError> {
        let mut out = Vec::with_capacity(tokens.len());
        for (i, t) in tokens.iter().enumerate() {
            q.check_cancelled()?;
            let name = &t.text;
            let key = folded_key(name);
            let preceding = i.checked_sub(1).and_then(|p| tokens.get(p));
            let after_number = preceding.is_some_and(|p| p.value().is_some());
            if t.kind != TokenKind::Word
                || name.chars().count() > 128
                || self.known(&key) && !(after_number && self.derived_before(&key))
                || self.roman_literal(name).is_some()
                || !self
                    .data
                    .zones
                    .meanings_of(name, &self.active_languages)
                    .is_empty()
            {
                out.push(t.clone());
                continue;
            }
            let tail = tokens.get(i.saturating_add(1)..).unwrap_or_default();
            let numeric = preceding
                .filter(|p| !t.space && p.value().is_some() && p.text.len() <= 2)
                .and_then(|p| self.radix_parts(&p.text, name));
            let Some(pieces) = numeric.or_else(|| self.pieces(name, i > 0 && !t.space, tail))
            else {
                out.push(t.clone());
                continue;
            };
            // A suffix can also be the end of a complete multiword name.
            // Only an unknown word can be split into smaller ones.
            if self.inside_phrase(tokens, i) {
                out.push(t.clone());
                continue;
            }
            let mut pos = t.span.start;
            for (n, text) in pieces.into_iter().enumerate() {
                let end = pos
                    .saturating_add(text.trim_matches('_').encode_utf16().count())
                    .min(t.span.end);
                let start = pos.min(end.saturating_sub(1));
                out.push(Token {
                    text,
                    span: Span { start, end },
                    space: n == 0 && t.space,
                    kind: TokenKind::Word,
                });
                pos = end;
            }
        }
        Ok(out)
    }
    /// A radix name can start with digits and end in an attached particle.
    fn radix_parts(&self, digits: &str, word: &str) -> Option<Vec<String>> {
        for (at, _) in word
            .char_indices()
            .rev()
            .take_while(|(position, _)| *position > 0)
        {
            let (name, particle) = word.split_at_checked(at)?;
            let key = folded_key(&format!("{digits}{name}"));
            if self.words.get(&key).is_some_and(|words| {
                words
                    .iter()
                    .any(|w| matches!(w.sense, Sense::Role(Production::RadixLiteral, _)))
            }) {
                for suffix in [format!("_{particle}"), particle.to_owned()] {
                    if self.words.contains_key(&folded_key(&suffix)) {
                        return Some(vec![name.to_owned(), suffix]);
                    }
                }
            }
        }
        None
    }

    fn inside_phrase(&self, tokens: &[Token], index: usize) -> bool {
        let starts = index.saturating_sub(8)..=index;
        starts.into_iter().any(|start| {
            let after = index.saturating_add(1).max(start.saturating_add(2));
            let after_number = start
                .checked_sub(1)
                .and_then(|p| tokens.get(p))
                .is_some_and(|p| p.value().is_some());
            let last = tokens.len().min(start.saturating_add(9));
            (after..=last).rev().any(|end| {
                let Some(phrase) = tokens.get(start..end) else {
                    return false;
                };
                let name = crate::tokens::key(phrase);
                let key = folded_key(&name);
                self.known(&key) && !(after_number && self.derived_before(&key))
                    || !self
                        .data
                        .zones
                        .meanings_of(&name, &self.active_languages)
                        .is_empty()
            })
        })
    }

    // An attached prefix can belong to a symbol with punctuation or to a
    // multiword name whose first word has no meaning in isolation.
    fn starts_spelling(&self, core: &str, tail: &[Token]) -> bool {
        let mut text = core.to_owned();
        for t in tail.iter().take(8) {
            if t.space {
                if !crate::tokens::begins_phrase(&text, &self.beginnings) {
                    break;
                }
                text.push(' ');
            }
            text.push_str(&t.text);
            if self.known(&folded_key(&text)) {
                return true;
            }
        }
        false
    }

    /// Where the words of `span` start. In a script without spaces a known word ends one.
    pub fn word_starts(&self, text: &str, span: Span) -> Vec<usize> {
        let words = span.text(text).unwrap_or_default();
        let letters: Vec<_> = words.char_indices().collect();
        let mut starts = BTreeSet::from([0]);
        for (i, &(at, c)) in letters.iter().enumerate() {
            let joins = |(b, c): (char, char)| {
                is_letter(b) && is_letter(c) || b.is_numeric() && c.is_numeric()
            };
            let before = i.checked_sub(1).and_then(|i| letters.get(i));
            if !c.is_whitespace() && !before.is_some_and(|(_, b)| joins((*b, c))) {
                starts.insert(at);
            }
            if starts.contains(&at) {
                let pairs = letters.iter().zip(letters.iter().skip(1)).skip(i).take(16);
                let ends = pairs.filter(|((_, b), (end, c))| {
                    let word = words.get(at..*end).map(folded_key);
                    (dense(*b) || dense(*c)) && word.is_some_and(|word| self.known(&word))
                });
                starts.extend(ends.map(|(_, (end, _))| *end));
            }
        }
        let units = |end: usize| words.get(..end).unwrap_or_default().encode_utf16().count();
        let starts = starts.into_iter().map(units);
        starts
            .map(|start| span.start.saturating_add(start))
            .collect()
    }

    fn pieces(&self, name: &str, glued: bool, tail: &[Token]) -> Option<Vec<String>> {
        let followed = tail
            .first()
            .is_some_and(|n| !n.space && n.value().is_some());
        let tight = name.chars().any(dense);
        // The whole of a derived rate is not one of its own parts.
        let known = |part: &str| {
            let key = folded_key(part);
            self.known(&key) && (part.len() < name.len() || !self.derived_before(&key))
        };
        let mut best = BTreeMap::new();
        best.insert(name.len(), Vec::<String>::new());
        let chars: Vec<_> = name
            .char_indices()
            .map(|(i, _)| i)
            .chain([name.len()])
            .collect();
        for (i, (start, ch)) in name
            .char_indices()
            .enumerate()
            .collect::<Vec<_>>()
            .into_iter()
            .rev()
        {
            if tight && start > 0 && is_combining_mark(ch) {
                continue;
            }
            for end in chars.iter().skip(i.saturating_add(1)).take(16).rev() {
                let Some(rest) = best.get(end) else { continue };
                if best
                    .get(&start)
                    .is_some_and(|v| v.len() <= rest.len().saturating_add(1))
                {
                    continue;
                }
                let part = name.get(start..*end)?;
                let key = folded_key(part);
                let valid = if tight {
                    known(part)
                        || !self
                            .data
                            .zones
                            .meanings_of(part, &self.active_languages)
                            .is_empty()
                } else {
                    self.words
                        .get(&key)
                        .is_some_and(|v| v.iter().any(|w| matches!(w.sense, Sense::Number(_))))
                };
                if valid {
                    let mut result = vec![part.to_string()];
                    result.extend(rest.iter().cloned());
                    best.insert(start, result);
                }
            }
        }
        if let Some(list) = best.remove(&0) {
            return Some(list);
        }
        if name.chars().any(|ch| ch as u32 > 0x24f)
            && name.chars().all(|c| {
                self.words
                    .get(&folded_key(&c.to_string()))
                    .is_some_and(|v| v.iter().any(|w| matches!(w.sense, Sense::Constant(_))))
            })
        {
            return Some(name.chars().map(|ch| ch.to_string()).collect());
        }
        let marked = |part: &str| self.words.contains_key(&folded_key(part));
        if followed && marked(&format!("{name}_")) {
            return Some(vec![format!("{name}_")]);
        }
        if glued && marked(&format!("_{name}")) {
            return Some(vec![format!("_{name}")]);
        }
        let mut longest = 0;
        let mut result = None;
        for &a in chars.iter().take(17) {
            let prefix = format!("{}_", name.get(..a)?);
            if a > 0 && !marked(&prefix) {
                continue;
            }
            for &b in chars.iter().rev().take(17) {
                let suffix = format!("_{}", name.get(b..)?);
                if b <= a || b.saturating_sub(a) <= longest || b < name.len() && !marked(&suffix) {
                    continue;
                }
                let core = name.get(a..b)?;
                if !known(core)
                    && !(a > 0 && b == name.len() && self.starts_spelling(core, tail))
                    && !self.data.zones.is_beginning(core)
                    && self
                        .data
                        .zones
                        .meanings_of(core, &self.active_languages)
                        .is_empty()
                {
                    continue;
                }
                let mut parts = Vec::new();
                if a > 0 {
                    parts.push(prefix.clone())
                }
                parts.push(core.into());
                if b < name.len() {
                    parts.push(suffix)
                }
                longest = b.saturating_sub(a);
                result = Some(parts)
            }
        }
        result
    }
}
