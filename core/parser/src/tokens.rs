//! Split before looking up words. Preserve original UTF-16 positions while
//! normalizing the spelling, so even expanded compatibility forms stay selectable.
use crate::*;
use unicode_normalization::{UnicodeNormalization, char::is_combining_mark};
use unitcast_number::{BigInt, decimal};

/// A letter, or a mark that is written on one.
pub fn is_letter(c: char) -> bool {
    c.is_alphabetic() || is_combining_mark(c)
}

/// A letter, or a mark or joiner that the spelling of a word needs.
pub fn is_part_of_word(c: char) -> bool {
    is_letter(c) || matches!(c, '\u{200c}' | '\u{200d}')
}

pub fn phrase_key(text: &str) -> String {
    if text.is_ascii()
        && !text.contains("  ")
        && text.trim() == text
        && !text.bytes().any(|c| c.is_ascii_control())
    {
        return text.to_owned();
    }
    let normalized = normalize(text);
    normalized.split_whitespace().collect::<Vec<_>>().join(" ")
}
fn plain_sign(sign: char) -> char {
    match sign {
        '−' | '–' | '‐' | '‑' => '-',
        '×' | '·' | '⋅' => '*',
        '÷' | '∕' | '⁄' => '/',
        other => other,
    }
}
fn normalize(text: &str) -> String {
    text.nfkc().map(plain_sign).collect()
}
pub fn folded_key(key: &str) -> String {
    fold_key(key, false)
}

/// A later letter can trigger accent decomposition for the entire phrase.
/// Keep both possible prefixes while testing whether to read another word.
pub(crate) fn begins_phrase(key: &str, prefixes: &std::collections::BTreeSet<String>) -> bool {
    prefixes.contains(&folded_key(key))
        || (!key.is_ascii() && prefixes.contains(&fold_key(key, true)))
}

fn fold_key(key: &str, later_accent: bool) -> String {
    let lower = key.to_lowercase();
    if lower.is_ascii() {
        return lower;
    }
    let long = later_accent || lower.encode_utf16().take(3).count() >= 3;
    let decompose =
        later_accent || long && lower.chars().any(|c| ('\u{c0}'..='\u{4ff}').contains(&c));
    let fold = |c: char| {
        if c == '\n' {
            return Some(c);
        }
        if matches!(c, '\u{307}' | '\u{200c}' | '\u{200d}' | '॰') {
            return None;
        }
        let optional = matches!(c as u32,0x300..=0x36f|0x591..=0x8ff|0x1ab0..=0x1aff|0x1dc0..=0x1dff|0xfe20..=0xfe2f);
        if long && (c as u32 == 0x640 || optional && is_combining_mark(c)) {
            return None;
        }
        // Only a few letters have equivalent forms. Search the table once
        // and find the start of the matching row only on a hit.
        const GROUPS: &str = include_str!("../data/folding.txt");
        let canonical = GROUPS
            .find(c)
            .and_then(|index| GROUPS.get(..index))
            .and_then(|prefix| prefix.rsplit('\n').next())
            .and_then(|row| row.chars().next());
        Some(canonical.unwrap_or(c))
    };
    if decompose {
        lower.nfd().filter_map(fold).collect()
    } else {
        lower.chars().filter_map(fold).collect()
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct Token {
    pub text: String,
    pub span: Span,
    pub space: bool,
    pub kind: TokenKind,
}
#[derive(Clone, Debug, PartialEq, Eq)]
pub enum TokenKind {
    Word,
    Number(Fraction),
    Sign,
    Exponent(i32),
    Index(Fraction),
    Fraction(i32, i32),
}
impl TokenKind {
    pub fn name(&self) -> &'static str {
        match self {
            Self::Word => "word",
            Self::Number(_) => "number",
            Self::Sign => "sign",
            Self::Exponent(_) => "exponent",
            Self::Index(_) => "index",
            Self::Fraction(_, _) => "fraction",
        }
    }
}
impl Token {
    /// A single digit appended to a name is its power unless the
    /// digit starts the next quantity in a compact sequence.
    pub(crate) fn takes_power(&self, digit: &Self, next: Option<&Self>) -> bool {
        self.kind == TokenKind::Word
            && self.span.end == digit.span.start
            && matches!(digit.text.as_bytes(), [b'2'..=b'9'])
            && next.is_none_or(|n| n.space || n.kind != TokenKind::Word)
    }

    pub fn value(&self) -> Option<&Fraction> {
        match &self.kind {
            TokenKind::Number(n) | TokenKind::Index(n) => Some(n),
            _ => None,
        }
    }
}

/// First code points of decimal sets. Decimal digits are encoded consecutively.
/// Compatibility decomposition alone would also change raised powers into digits.
const ZEROS: &[u32] = &[
    0x660, 0x6f0, 0x7c0, 0x966, 0x9e6, 0xa66, 0xae6, 0xb66, 0xbe6, 0xc66, 0xce6, 0xd66, 0xde6,
    0xe50, 0xed0, 0xf20, 0x1040, 0x1090, 0x17e0, 0x1810, 0x1946, 0x19d0, 0x1a80, 0x1a90, 0x1b50,
    0x1bb0, 0x1c40, 0x1c50, 0xa620, 0xa8d0, 0xa900, 0xa9d0, 0xa9f0, 0xaa50, 0xabf0, 0xff10,
    0x104a0, 0x10d30, 0x10d40, 0x11066, 0x110f0, 0x11136, 0x111d0, 0x112f0, 0x11450, 0x114d0,
    0x11650, 0x116c0, 0x116d0, 0x116da, 0x11730, 0x118e0, 0x11950, 0x11bf0, 0x11c50, 0x11d50,
    0x11da0, 0x11de0, 0x11f50, 0x16130, 0x16a60, 0x16ac0, 0x16b50, 0x16d70, 0x1ccf0, 0x1d7ce,
    0x1d7d8, 0x1d7e2, 0x1d7ec, 0x1d7f6, 0x1e140, 0x1e2f0, 0x1e4f0, 0x1e5f1, 0x1e950, 0x1fbf0,
];
fn plain(c: char, locale: &LocaleData) -> char {
    match c {
        '٪' => '%',
        '،' | '、' | '，' => ',',
        '．' => '.',
        '؟' => '?',
        '؛' => ';',
        '←' => '→',
        '٫' => locale.decimal_separator,
        '٬' => locale.group_separator.unwrap_or(c),
        _ if !c.is_ascii() && c.is_numeric() => {
            let code = c as u32;
            let offset = ZEROS.partition_point(|zero| *zero <= code);
            offset
                .checked_sub(1)
                .and_then(|i| ZEROS.get(i))
                .and_then(|zero| char::from_digit(code.saturating_sub(*zero), 10))
                .unwrap_or(c)
        }
        _ => c,
    }
}
const RAISED: &str = "⁰¹²³⁴⁵⁶⁷⁸⁹";
const LOWERED: &str = "₀₁₂₃₄₅₆₇₈₉";

pub(crate) fn key(tokens: &[Token]) -> String {
    let mut result = String::new();
    for token in tokens {
        if token.space && !result.is_empty() {
            result.push(' ')
        }
        result.push_str(&token.text);
    }
    result
}

struct Scanner<'a> {
    text: &'a [char],
    parser: &'a Parser,
    locale: &'a LocaleData,
    start: usize,
    dates_until: usize,
    groups: Vec<usize>,
    tokens: Vec<Token>,
}
impl Parser {
    pub fn tokens(&self, query: &Query) -> Result<Vec<Token>, ParseError> {
        self.scan(query, |_| None)
    }
    pub(crate) fn scan(
        &self,
        query: &Query,
        earlier_error: impl FnOnce(&[Token]) -> Option<ParseError>,
    ) -> Result<Vec<Token>, ParseError> {
        let size = query.text.encode_utf16().count();
        let large = ParseError {
            reason: Reason::TooComplex,
            span: Span {
                start: 0,
                end: size,
            },
        };
        if size > 20_000 {
            return Err(large);
        }
        let chars: Vec<_> = query
            .text
            .chars()
            .map(|ch| plain(ch, &query.locale))
            .collect();
        let mut scan = Scanner {
            text: &chars,
            parser: self,
            locale: &query.locale,
            start: 0,
            dates_until: 0,
            groups: vec![0],
            tokens: Vec::new(),
        };
        // Normalizing a supplementary decimal digit replaces a surrogate pair
        // with one ASCII character. Measure spans in the original spelling.
        let mut original = query.text.chars();
        let mut width = |start: usize, end: usize| {
            let n = end.saturating_sub(start);
            if size == chars.len() {
                n
            } else {
                original.by_ref().take(n).map(char::len_utf16).sum()
            }
        };
        let mut offset = 0usize;
        while scan.start < chars.len() {
            query.check_cancelled()?;
            let start = scan.run(scan.start, char::is_whitespace);
            offset = offset.saturating_add(width(scan.start, start));
            if start >= chars.len() {
                break;
            }
            if scan.tokens.len() >= 1000 {
                return Err(large);
            }
            let space = start > scan.start;
            scan.start = start;
            let (end, text, kind) = scan.token(space);
            if end <= start {
                return Err(large);
            }
            let span = Span {
                start: offset,
                end: offset.saturating_add(width(start, end)),
            };
            offset = span.end;
            let Some(kind) = kind else {
                return Err(earlier_error(&scan.tokens).unwrap_or(ParseError {
                    reason: Reason::InvalidNumber,
                    span,
                }));
            };
            scan.tokens.push(Token {
                span,
                text,
                space,
                kind,
            });
            scan.start = end;
        }
        while scan.tokens.last().is_some_and(|t| {
            t.kind == TokenKind::Sign && self.data.ignored_endings.contains(&t.text)
        }) {
            scan.tokens.pop();
        }
        Ok(scan.tokens)
    }
}
impl Scanner<'_> {
    fn ch(&self, i: usize) -> char {
        self.text.get(i).copied().unwrap_or_default()
    }
    fn range(&self, a: usize, b: usize) -> &[char] {
        self.text.get(a..b).unwrap_or_default()
    }
    fn run(&self, i: usize, test: impl Fn(char) -> bool) -> usize {
        i.saturating_add(
            self.text
                .get(i..)
                .unwrap_or_default()
                .iter()
                .take_while(|c| test(**c))
                .count(),
        )
    }
    fn digits(&self, i: usize) -> usize {
        self.run(i, |c| c.is_ascii_digit())
    }
    fn token(&mut self, space: bool) -> (usize, String, Option<TokenKind>) {
        let start = self.start;
        let first = self.ch(start);
        let second = start.saturating_add(1);
        let next = self.ch(second);
        if first.is_ascii_digit() && start >= self.dates_until {
            self.dates_until = self.date_end(start).unwrap_or(start);
        }
        let in_date = start < self.dates_until;
        if in_date && first.is_ascii_digit() {
            let end = self.digits(start);
            let digits: String = self.range(start, end).iter().collect();
            let kind = decimal(&digits).ok().map(TokenKind::Number);
            return (end, digits, kind);
        }
        let dot_after_abbreviation = first == '.'
            && !space
            && self
                .tokens
                .last()
                .is_some_and(|t| t.kind == TokenKind::Word && self.parser.abbreviation(&t.text));
        let point = first == self.locale.decimal_separator
            || first == '.' && self.locale.group_separator != Some('.');
        if !in_date
            && (first.is_ascii_digit() || point && next.is_ascii_digit() && !dot_after_abbreviation)
        {
            return self.number(start, false);
        }
        if first == '_'
            && (next.is_ascii_digit()
                || next == self.locale.decimal_separator
                    && self.ch(second.saturating_add(1)).is_ascii_digit())
        {
            return self.number(second, true);
        }
        if RAISED.contains(first) || first == '⁻' || LOWERED.contains(first) {
            let down = LOWERED.contains(first);
            let set = if down { LOWERED } else { RAISED };
            let end = self.run(second, |c| set.contains(c));
            let digits = normalize(&self.range(start, end).iter().collect::<String>());
            let kind = if down {
                decimal(&digits).ok().map(TokenKind::Index)
            } else {
                digits.parse().ok().map(TokenKind::Exponent)
            };
            return (end, digits, kind);
        }
        if first.is_alphabetic() {
            let end = self.run(second, is_part_of_word);
            return (
                end,
                normalize(&self.range(start, end).iter().collect::<String>()),
                Some(TokenKind::Word),
            );
        }
        let (end, sign) = match (first, next) {
            ('-', '>') => (second.saturating_add(1), "→".into()),
            ('*', '*') => (second.saturating_add(1), "^".into()),
            (':', c)
                if space
                    && c.is_whitespace()
                    && matches!(
                        self.ch(self.run(second, char::is_whitespace)),
                        '0'..='9' | '('
                    ) =>
            {
                (second, "/".into())
            }
            _ => (second, normalize(&first.to_string())),
        };
        match sign.as_str() {
            "(" => self
                .groups
                .push(if self.after_function() { usize::MAX } else { 0 }),
            ")" if self.groups.len() > 1 => {
                self.groups.pop();
            }
            _ => {}
        }
        let kind = sign
            .split_once('/')
            .and_then(|(a, b)| Some(TokenKind::Fraction(a.parse().ok()?, b.parse().ok()?)))
            .unwrap_or(TokenKind::Sign);
        (end, sign, Some(kind))
    }
    // Commas separate arguments until the end of the list at this
    // parenthesis depth. A three-digit group beginning with zero makes
    // the commas grouping separators throughout a bare list.
    fn separated(&mut self, start: usize) -> bool {
        if self.groups.last().is_some_and(|end| start < *end) {
            return true;
        }
        let mut head = self.tokens.as_slice();
        if let Some((last, rest)) = head.split_last()
            && last.text == "-"
        {
            head = rest
        }
        if !head.last().is_some_and(|t| t.kind == TokenKind::Word) {
            return false;
        }
        let Some((i, f)) = (1..=9).rev().find_map(|n| {
            let i = head.len().checked_sub(n)?;
            self.parser.function(&key(head.get(i..)?)).map(|f| (i, f))
        }) else {
            return false;
        };
        if f.function.arity().is_some()
            || i.checked_sub(1)
                .and_then(|j| head.get(j))
                .is_some_and(|t| t.value().is_some() || matches!(t.kind, TokenKind::Fraction(..)))
        {
            return false;
        }
        let mut depth = 0usize;
        let mut previous = ' ';
        let mut stop = self.text.len();
        for (i, &c) in self.text.iter().enumerate().skip(start) {
            if c.is_whitespace() {
                continue;
            }
            let signed = matches!(previous, ',' | ';');
            let space_before = i.checked_sub(1).is_some_and(|j| self.ch(j).is_whitespace());
            let next = self.text.get(i.saturating_add(1)).copied().unwrap_or(' ');
            let space_after = next.is_whitespace();
            if depth == 0
                && (match plain_sign(c) {
                    ')' | '*' => true,
                    // A slash in a fraction or a unit belongs to the
                    // argument. A divisor outside ends the list.
                    '/' => {
                        space_before
                            || space_after
                            || next == '('
                            || next.is_ascii_digit() && !previous.is_ascii_digit()
                    }
                    ':' => space_before && space_after,
                    '+' | '-' => {
                        let exponent = !space_before
                            && self
                                .parser
                                .data
                                .number_syntax
                                .exponent_marks
                                .contains(&previous)
                            && next.is_ascii_digit()
                            && i.checked_sub(2)
                                .is_some_and(|j| self.ch(j).is_ascii_digit());
                        !exponent
                            && !matches!(previous, ',' | ';' | '(' | '^')
                            && (c != '-'
                                || space_before
                                || !previous.is_alphabetic()
                                || !next.is_alphabetic())
                    }
                    _ => {
                        c.is_alphabetic()
                            && !signed
                            && i.checked_sub(1)
                                .is_some_and(|j| !self.ch(j).is_alphabetic())
                            && self.operator_at(i)
                    }
                })
            {
                stop = i;
                break;
            }
            if c == '(' {
                depth = depth.saturating_add(1)
            }
            if c == ')' {
                depth = depth.saturating_sub(1)
            }
            if c == ','
                && previous.is_ascii_digit()
                && self.ch(i.saturating_add(1)) == '0'
                && self.ch(i.saturating_add(2)).is_ascii_digit()
                && self.ch(i.saturating_add(3)).is_ascii_digit()
                && !self.ch(i.saturating_add(4)).is_ascii_digit()
            {
                return false;
            }
            previous = c;
        }
        if let Some(end) = self.groups.last_mut() {
            *end = stop
        }
        true
    }

    fn operator_at(&self, start: usize) -> bool {
        let mut i = start;
        for _ in 0..3 {
            i = self.run(i, is_letter);
            let phrase = self.range(start, i).iter().collect::<String>();
            if self
                .parser
                .words
                .get(&folded_key(&phrase))
                .is_some_and(|ws| {
                    ws.iter()
                        .any(|w| matches!(w.sense, crate::lexicon::Sense::Operator(_)))
                })
            {
                return true;
            }
            if self.ch(i) != ' ' || !self.ch(i.saturating_add(1)).is_alphabetic() {
                break;
            }
            i = i.saturating_add(1);
        }
        false
    }
    fn after_function(&self) -> bool {
        let name = |tokens: &[Token]| {
            (1..=2).find_map(|n| {
                self.parser
                    .function(&key(tokens.get(tokens.len().checked_sub(n)?..)?))
            })
        };
        if name(&self.tokens).is_some() {
            return true;
        }
        self.tokens.split_last().is_some_and(|(last, head)| {
            (!last.space && last.value().is_some() || matches!(last.kind, TokenKind::Index(_)))
                && name(head).is_some_and(|f| f.indexed)
        })
    }
    fn date_end(&self, start: usize) -> Option<usize> {
        let after = |i: usize| self.run(i.saturating_add(1), char::is_whitespace);
        let a = self.digits(start);
        let b = after(a);
        let c = self.digits(b);
        if self.ch(a) != '.' || self.ch(c) != '.' || !(1..=2).contains(&c.saturating_sub(b)) {
            return None;
        }
        let d = after(c);
        let e = self.digits(d);
        let lengths = (a.saturating_sub(start), e.saturating_sub(d));
        match lengths {
            // With neither decimal nor grouping dots, an overlong first
            // field still leaves the separators for date diagnostics.
            (3.., 4)
                if self.locale.decimal_separator != '.'
                    && self.locale.group_separator != Some('.') =>
            {
                Some(e)
            }
            (1..=2, 4) | (4, 1..=2)
                if self.ch(e) != '.' || !self.ch(e.saturating_add(1)).is_ascii_digit() =>
            {
                Some(self.run(e, |c| c == '.'))
            }
            (1..=2, 0) if self.ch(d) != '.' => Some(c.saturating_add(1)),
            _ => None,
        }
    }
    fn number(&mut self, start: usize, index: bool) -> (usize, String, Option<TokenKind>) {
        let syntax = &self.parser.data.number_syntax;
        let second = start.saturating_add(1);
        let convert = if index {
            TokenKind::Index
        } else {
            TokenKind::Number
        };
        if self.ch(start) == '0'
            && let Some(&radix) = syntax
                .radix_prefixes
                .get(&self.ch(second).to_ascii_lowercase())
                .filter(|n| (2..=36).contains(*n))
        {
            let begin = second.saturating_add(1);
            let end = self.run(begin, char::is_alphanumeric);
            let digits: String = self.range(begin, end).iter().collect();
            let value = (!digits.is_empty()
                && digits.len() <= 20_000
                && digits.chars().all(|c| c.is_digit(radix)))
            .then(|| BigInt::parse_bytes(digits.as_bytes(), radix))
            .flatten()
            .map(Fraction::from_integer)
            .map(convert);
            return (
                end,
                self.range(start, end)
                    .iter()
                    .collect::<String>()
                    .to_ascii_lowercase(),
                value,
            );
        }
        let separated = self.locale.group_separator == Some(',') && self.separated(start);
        let group = self
            .locale
            .group_separator
            .filter(|&g| g != ',' || !index && !separated);
        let decimal_mark = self.locale.decimal_separator;
        let mut end = self.digits(start);
        let mut digits: String = self.range(start, end).iter().collect();
        let mut decimal_seen = false;
        let mut groups = vec![digits.len()];
        let mut valid = true;
        loop {
            let c = self.ch(end);
            let begin = end.saturating_add(1);
            let to = self.digits(begin);
            let n = to.saturating_sub(begin);
            if n == 0 {
                // A run of adjacent separators followed by digits belongs to
                // one malformed literal. Keep its exponent in the span too.
                let separator = |ch| ch == decimal_mark || Some(ch) == group && !ch.is_whitespace();
                if separator(c) {
                    let next = self.run(begin, separator);
                    if next > begin && self.ch(next).is_ascii_digit() {
                        end = self.digits(next);
                        valid = false;
                        continue;
                    }
                }
                if c == decimal_mark
                    && c != ','
                    && !self.ch(begin).is_alphanumeric()
                    && self.ch(begin) != decimal_mark
                {
                    digits.push('.');
                    end = begin;
                    valid &= !decimal_seen;
                }
                break;
            }
            let other = matches!(c, '\'' | '’')
                || c.is_whitespace() && group.is_some_and(|g| g.is_whitespace() || g == '.');
            let dotted = c == '.'
                && decimal_mark != '.'
                && group.is_some_and(|g| g.is_whitespace())
                && n == 3
                && matches!(self.ch(to), '.' | ',');
            if c == decimal_mark
                || c == '.' && group != Some('.') && !dotted && !(groups.len() > 1 && n == 3)
                || c == '.' && group == Some('.') && n < 3 && !matches!(self.ch(to), '.' | ',')
            {
                valid &= !decimal_seen;
                decimal_seen = true;
                digits.push('.');
            } else if Some(c) == group && !c.is_whitespace()
                || dotted
                || c == '.' && groups.len() > 1 && n == 3
                || other
                    && n == 3
                    && !decimal_seen
                    && digits.len().saturating_sub(1) < 3usize.saturating_mul(groups.len())
            {
                valid &= !decimal_seen;
                groups.push(n);
            } else {
                break;
            }
            digits.extend(self.range(begin, to));
            end = to;
        }
        if groups.len() > 1 {
            let first = groups.first().copied().unwrap_or(0);
            let middle = groups
                .get(1..groups.len().saturating_sub(1))
                .unwrap_or_default();
            valid &= groups.last() == Some(&3)
                && ((1..=3).contains(&first) && middle.iter().all(|n| *n == 3)
                    || self.locale.pairs
                        && (1..=2).contains(&first)
                        && middle.iter().all(|n| *n == 2));
        }
        if syntax.exponent_marks.contains(&self.ch(end)) {
            let mut begin = end.saturating_add(1);
            if matches!(self.ch(begin), '+' | '-') {
                begin = begin.saturating_add(1)
            }
            let to = self.digits(begin);
            if to > begin {
                digits.extend(self.range(end, to));
                end = to
            }
        }
        let value = valid.then(|| decimal(&digits).ok()).flatten().map(convert);
        (end, digits, value)
    }
}
