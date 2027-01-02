//! Use Rust's token grammar for literals, including raw strings, escapes,
//! byte strings and macro arguments. Comments are inspected separately.
use proc_macro2::{TokenStream, TokenTree};
use regex::Regex;
use std::{ops::Range, sync::LazyLock};
static FIELD: LazyLock<Regex> = LazyLock::new(|| Regex::new(r"\{[\w.]*(:[^{}]*)?\}").unwrap());

pub(super) struct Source {
    pub code: String,
    pub identifiers: Vec<String>,
    pub literals: Vec<String>,
    pub comments: Vec<String>,
}

impl Source {
    pub fn read(source: &str) -> Self {
        let mut result = Source {
            code: String::new(),
            identifiers: vec![],
            literals: vec![],
            comments: vec![],
        };
        let mut ranges = Vec::new();
        result.tokens(source.parse().unwrap(), source, &mut ranges);
        let mut cursor = 0;
        for (range, word) in ranges {
            let prefix = &source[cursor..range.start];
            result.append(prefix);
            result.code.push_str(if word {
                " WORD_LITERAL "
            } else {
                " OTHER_LITERAL "
            });
            cursor = range.end;
        }
        result.append(&source[cursor..]);
        result
    }
    fn tokens(
        &mut self,
        stream: TokenStream,
        source: &str,
        ranges: &mut Vec<(Range<usize>, bool)>,
    ) {
        for token in stream {
            match token {
                TokenTree::Group(group) => self.tokens(group.stream(), source, ranges),
                TokenTree::Ident(id) => {
                    let range = id.span().byte_range();
                    let before = source[..range.start].trim_end();
                    let after = source[range.end..].trim_start();
                    // Rust syntax and calls to the standard library also
                    // contain tokens that are trade codes. Bindings, fields
                    // and declarations of the same names are still checked.
                    let rust_syntax = match id.to_string().as_str() {
                        "dyn" => true,
                        "std" => after.starts_with("::"),
                        "Item" => before.ends_with("Iterator<") && after.starts_with('='),
                        "rev" | "rem_euclid" => before.ends_with('.') && after.starts_with('('),
                        _ => false,
                    };
                    if !rust_syntax {
                        self.identifiers.push(id.to_string());
                    }
                }
                TokenTree::Literal(lit) => {
                    let range = lit.span().byte_range();
                    // Documentation comments are synthetic attributes.
                    if source[range.clone()].starts_with('/') {
                        continue;
                    }
                    let text = match syn::parse2::<syn::Lit>(TokenTree::Literal(lit).into())
                        .unwrap()
                    {
                        syn::Lit::Str(x) => x.value(),
                        syn::Lit::Char(x) => x.value().to_string(),
                        syn::Lit::Byte(x) => char::from(x.value()).to_string(),
                        syn::Lit::ByteStr(x) => String::from_utf8_lossy(&x.value()).into_owned(),
                        syn::Lit::CStr(x) => x.value().to_string_lossy().into_owned(),
                        _ => continue,
                    };
                    let is_format = source[..range.start].trim_end().ends_with("format!(");
                    let word = if is_format {
                        FIELD
                            .replace_all(&text, " ")
                            .chars()
                            .any(char::is_alphabetic)
                    } else {
                        text.chars().any(char::is_alphabetic)
                    };
                    ranges.push((range, word));
                    self.literals.push(text);
                }
                _ => {}
            }
        }
    }
    fn append(&mut self, mut text: &str) {
        while let Some(start) = text.find("//").into_iter().chain(text.find("/*")).min() {
            self.code.push_str(&text[..start]);
            text = &text[start..];
            let end = if text.starts_with("//") {
                text.find('\n').unwrap_or(text.len())
            } else {
                text.find("*/").map_or(text.len(), |n| n + 2)
            };
            self.comments.push(text[..end].to_owned());
            self.code.push(' ');
            text = &text[end..];
        }
        self.code.push_str(text);
    }
}

pub fn word_branch(raw: &str) -> Option<String> {
    let source = Source::read(raw);
    let comparison = r"(?:eq|ne|eq_ignore_ascii_case|starts_with|ends_with|contains|strip_prefix|strip_suffix|cmp|find|split_once|insert)";
    let patterns = [
        r"(?:==|!=)\s*&?\s*WORD_LITERAL".to_string(),
        r"WORD_LITERAL\s*(?:==|!=|=>|\|)".to_string(),
        format!(r"\.\s*{comparison}\s*\(\s*&?\s*WORD_LITERAL"),
        format!(r"WORD_LITERAL\s*\.\s*{comparison}\s*\("),
        r"\[[^\]]*?\bWORD_LITERAL\b|\bmatches\s*!\s*\([^)]*?\bWORD_LITERAL\b".to_string(),
    ];
    Regex::new(&patterns.join("|"))
        .unwrap()
        .find(&source.code)
        .map(|m| m.as_str().to_owned())
}

pub fn parser_violations(raw: &str) -> Vec<String> {
    let source = Source::read(raw);
    let prohibited=Regex::new(concat!(
        r"\b(?:unitcast_rules|unitcast_catalog|androidx?|rand|rand_core|random|thread_local|SystemTime|Instant|Local|Utc|std::env|LazyLock)\b",
        r"|\bstd\s*::\s*(?:\*|(?:\{[^;]*?)?\b(?:io|env|fs|net|path|process|thread|time|os)\b)",
        r"|::\s*(?:now|system|try_system|local_offset_at|current_dir|random)\s*\(",
        r"|\bTimeZone\s*::\s*get\b|\bstatic\s+(?:mut\s+)?\w+\s*:",
        r"|\b(?:env|option_env|print|println|eprintln|dbg|include)\s*!"
    )).unwrap();
    let mut found = prohibited
        .find_iter(&source.code)
        .map(|m| m.as_str().to_owned())
        .collect::<Vec<_>>();
    for path in source.literals {
        if path.starts_with('/') && path.contains("data/") || path.starts_with("../../") {
            found.push(path);
        }
    }
    found
}

/// The form of an answer, known only beside a complete expression.
pub fn names_target(raw: &str) -> bool {
    let code = Source::read(raw).code;
    Regex::new(r"\b(?:Target|Tree)\b|\bunitcast_parser\s*::\s*\*")
        .unwrap()
        .is_match(&code)
}

pub fn rule_leak(raw: &str) -> bool {
    let code = Source::read(raw).code;
    Regex::new(concat!(
        r"\b(?:crate|super)\s*::|\bunitcast_rules\b|\binclude\s*!",
        r"|\b(?:CatalogUnit|UnitReading|UnitSpelling|UnitFactor|ParserData|Parser|Reading|RuleRegistry)\b",
    )).unwrap().is_match(&code)
}
