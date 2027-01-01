//! The catalog is the dictionary. Context roles are legal everywhere.
//! Ordinary words remain legal in prose and identifiers, but never in a
//! quantity in prose or a literal in the parser.
use super::syntax::Source;
use regex::Regex;
use std::collections::BTreeSet;
use unitcast_catalog::Vocabulary;

const CONTEXT: &str =
    "per at in of off on for by into than after before from to until a an percent";
const ORDINARY: &str = "second minute hour day week month year time point bar degree length area volume power force speed weight data bit byte may all as atom chain colon dot min nano one piece span token try user val";
const TOKEN: &str = r"\p{L}[\p{L}\p{N}]*|[\p{Sc}\p{So}]";

type Set = BTreeSet<String>;
pub struct Forbidden {
    names: Set,
    symbols: Set,
    strict: Set,
    prose_symbols: Set,
    longest: usize,
    token: Regex,
    letter: Regex,
    template: Regex,
    quantity: Regex,
    list: Regex,
}

fn single_letter(text: &str) -> bool {
    text.chars().count() == 1 && text.starts_with(char::is_alphabetic)
}

impl Forbidden {
    pub fn new(vocabulary: Vocabulary) -> Self {
        let token = Regex::new(TOKEN).unwrap();
        let normalize = |text: &str| {
            token
                .find_iter(text)
                .map(|m| m.as_str())
                .collect::<Vec<_>>()
                .join(" ")
        };
        let context = CONTEXT.split_ascii_whitespace().collect::<BTreeSet<_>>();
        let ordinary = ORDINARY.split_ascii_whitespace().collect::<BTreeSet<_>>();
        let names = vocabulary
            .names
            .into_iter()
            .map(|name| normalize(&name.to_lowercase()))
            .filter(|s| !s.is_empty() && !context.contains(s.as_str()))
            .collect::<Set>();
        let symbols = vocabulary
            .symbols
            .into_iter()
            .map(|s| normalize(&s))
            .filter(|s| !s.is_empty() && !context.contains(s.as_str()))
            .collect::<Set>();
        let strict = names
            .iter()
            .filter(|s| {
                !single_letter(s)
                    && !ordinary.contains(s.as_str())
                    && !ordinary.contains(s.strip_suffix('s').unwrap_or(s))
            })
            .cloned()
            .collect();
        let longest = names
            .iter()
            .chain(&symbols)
            .map(|s| s.split(' ').count())
            .max()
            .unwrap_or(1);
        let number = r"(?:\d|\([\d\s.,+\-*/×·^()]+\))[\s-]*";
        let word = r"\p{L}[\p{L}\p{N}]*";
        let operator = r"\s*[/*·×]\s*\(?\s*";
        let quantity = Regex::new(&format!(
            r"(?i)(?:{number}(?:{operator})?|\bper\s+)({word}(?:(?:\s+{word})?{operator}{word})*)"
        ))
        .unwrap();
        let prose_symbols = symbols
            .iter()
            .filter(|s| !ordinary.contains(s.as_str()))
            .cloned()
            .collect();
        Self {
            prose_symbols,
            names,
            symbols,
            strict,
            longest,
            token,
            quantity,
            template: Regex::new(r"\{[\w.]*(:[^{}]*)?\}").unwrap(),
            letter: Regex::new(r"\d\s*(\p{L})\b").unwrap(),
            list: Regex::new(&format!(r"^(?:{TOKEN}|[\s\d/*·×^,;|\-])+$")).unwrap(),
        }
    }

    fn phrases(&self, words: &[&str], names: &Set, symbols: Option<&Set>, out: &mut Set) {
        for i in 0..words.len() {
            let mut phrase = String::new();
            for word in words[i..].iter().take(self.longest) {
                if !phrase.is_empty() {
                    phrase.push(' ');
                }
                phrase.push_str(word);
                if !single_letter(&phrase)
                    && (names.contains(&phrase.to_lowercase())
                        || symbols.is_some_and(|set| set.contains(&phrase)))
                {
                    out.insert(phrase.clone());
                }
            }
        }
    }
    fn scan(&self, text: &str, prose: bool, out: &mut Set) {
        let words = self
            .token
            .find_iter(text)
            .map(|m| m.as_str())
            .collect::<Vec<_>>();
        let names = if prose { &self.strict } else { &self.names };
        self.phrases(
            &words,
            names,
            Some(if prose {
                &self.prose_symbols
            } else {
                &self.symbols
            }),
            out,
        );
        for letter in self.letter.captures_iter(text) {
            let c = &letter[1];
            if self.symbols.contains(c) || self.names.contains(&c.to_lowercase()) {
                out.insert(c.into());
            }
        }
        if prose {
            for quantity in self.quantity.captures_iter(text) {
                for token in self.token.find_iter(&quantity[1]) {
                    let word = token.as_str();
                    if self.names.contains(&word.to_lowercase()) {
                        out.insert(word.into());
                    }
                }
            }
        }
    }
    pub fn text(&self, text: &str) -> Set {
        let mut found = Set::new();
        self.scan(text, false, &mut found);
        found
    }
    pub fn source(&self, code: &str) -> Set {
        let rust = Source::read(code);
        let mut found = Set::new();
        for id in rust.identifiers {
            let words = identifier_parts(&id);
            self.phrases(&words, &self.strict, None, &mut found);
        }
        for comment in rust.comments {
            self.scan(&comment, true, &mut found);
        }
        for literal in rust.literals {
            let text = self.template.replace_all(&literal, " ");
            self.scan(&text, false, &mut found);
        }
        found
    }
    fn unit_list(&self, text: &str) -> bool {
        let mut words = self.token.find_iter(text).map(|m| m.as_str()).peekable();
        self.list.is_match(text)
            && words.peek().is_some()
            && words.all(|w| {
                !single_letter(w)
                    && (self.symbols.contains(w) || self.names.contains(&w.to_lowercase()))
            })
    }
    pub fn literals(&self, code: &str) -> Set {
        Source::read(code)
            .literals
            .into_iter()
            .map(|s| self.template.replace_all(&s, " ").into_owned())
            .filter(|s| self.unit_list(s))
            .collect()
    }
    /// Match comments and literals in one pass, so a quote inside a comment
    /// cannot open a string and a URL cannot hide the rest of a string.
    pub fn kotlin_literals(&self, code: &str) -> Set {
        use std::sync::LazyLock;
        static PARTS: LazyLock<Regex> = LazyLock::new(|| {
            Regex::new(
            r#"//[^\n]*|/\*[\s\S]*?\*/|"{3}[\s\S]*?"{3}|"(?:\\.|[^"\\\n])*"|'(?:\\[^']+|[^'\\])'"#
        ).unwrap()
        });
        static TEMPLATE: LazyLock<Regex> = LazyLock::new(|| {
            Regex::new(r"\$(?:\{[^{}]*\}|`[^`]+`|[\p{L}_][\p{L}\p{N}_]*)").unwrap()
        });
        PARTS
            .find_iter(code)
            .map(|part| part.as_str())
            .filter(|s| !s.starts_with('/'))
            .map(|s| {
                let value = s.trim_matches(['"', '\'']).replace(r#"\""#, " ");
                TEMPLATE.replace_all(&value, " ").into_owned()
            })
            .filter(|s| self.unit_list(s))
            .collect()
    }
}

/// Rust uses both snake_case and UpperCamelCase. Keep acronyms together.
fn identifier_parts(id: &str) -> Vec<&str> {
    let mut parts = Vec::new();
    for fragment in id
        .split(|c: char| !c.is_alphabetic())
        .filter(|s| !s.is_empty())
    {
        let mut start = 0;
        let mut previous_upper = false;
        let mut chars = fragment.char_indices().peekable();
        while let Some((i, c)) = chars.next() {
            let upper = c.is_uppercase();
            if i > 0
                && upper
                && (!previous_upper || chars.peek().is_some_and(|(_, c)| c.is_lowercase()))
            {
                parts.push(&fragment[start..i]);
                start = i;
            }
            previous_upper = upper;
        }
        parts.push(&fragment[start..]);
    }
    parts
}
