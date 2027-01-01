#![forbid(unsafe_code)]
#![allow(
    clippy::unwrap_used,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects
)]
//! Reproducible, configurable mutation testing of the entire public API.
//! Each worker uses a shared engine with independent settings and history.
mod support;

use serde_json::Value;
use unitcast::{Pick, Reason, Response, Scores};

struct Seed(u64);
impl Seed {
    fn next(&mut self, n: usize) -> usize {
        self.0 ^= self.0 << 13;
        self.0 ^= self.0 >> 7;
        self.0 ^= self.0 << 17;
        (self.0 as usize) % n
    }
    fn mutate(&mut self, source: &str) -> String {
        let mut bytes: Vec<_> = source.chars().collect();
        let parts = [
            "-",
            "%%",
            "!²",
            "*",
            "^",
            "/",
            "→",
            "…",
            "\0",
            "\u{200f}",
            "\u{10ffff}",
            "𝟙",
            "∞",
            "−",
            "3e999999999",
            "+",
            "()",
            "²",
            "\r\n",
            "\u{301}",
            "ساعة",
            "年",
            "초",
            "km",
            " in ",
            "1/3",
            " + ",
        ];
        for _ in 0..=self.next(5) {
            let at = self.next(bytes.len() + 1);
            let n = self.next((bytes.len() - at).min(7) + 1);
            let s = parts[self.next(parts.len())];
            bytes.splice(at..at + n, s.chars());
        }
        bytes.into_iter().collect()
    }
}
fn validate(text: &str, r: &Response) {
    let valid = |s: unitcast::Span| s.start <= s.end && s.end <= text.encode_utf16().count();
    if let Some(error) = &r.error {
        assert_ne!(error.reason, Reason::Internal, "{text:?}");
        assert!(valid(error.span), "{text:?}: {error:?}");
        assert!(r.answers.is_empty());
    }
    for menu in &r.menus {
        assert!(valid(menu.span), "{text:?}: {menu:?}");
        assert!(
            menu.options.iter().any(|x| x.reading == menu.selected),
            "{text:?}: {menu:?}"
        );
    }
    if let Some(line) = &r.parsed {
        for s in &line.segments {
            assert!(
                valid(s.source) && s.printed.end <= line.text.encode_utf16().count(),
                "{text:?}: {line:?}"
            );
        }
    }
}
#[test]
fn mutate_queries_across_concurrent_sessions() {
    let reader = support::engine(&["en", "de", "es", "ar", "ko", "ja"], "en");
    let corpus = include_str!("../../data/corpus/corpus.jsonl")
        .lines()
        .filter(|s| !s.is_empty())
        .map(|line| {
            serde_json::from_str::<Value>(line).unwrap()["query"]
                .as_str()
                .unwrap()
                .to_owned()
        })
        .collect::<Vec<_>>();
    let seed = std::env::var("UNITCAST_SEED")
        .ok()
        .and_then(|v| v.parse().ok())
        .unwrap_or(61_u64);
    let runs = std::env::var("UNITCAST_FUZZ")
        .ok()
        .and_then(|v| v.parse().ok())
        .unwrap_or(512);
    std::thread::scope(|scope| {
        for (i, locale) in ["de", "es", "ar", "ko", "ja", "en"].iter().enumerate() {
            let reader = &reader;
            let corpus = &corpus;
            scope.spawn(move || {
                let mut s = Seed(seed.wrapping_add(i as u64) | 1);
                let mut request = support::request(locale);
                for j in (i..runs).step_by(6) {
                    let ix = s.next(corpus.len());
                    let text = s.mutate(&corpus[ix]);
                    request.count = 1 + s.next(18);
                    request.picks = Pick::decode(&text).into_iter().collect();
                    request.favourites = Scores::decode(&text);
                    let result = reader.answer(&text, &request);
                    validate(&text, &result);
                    if j % 11 == 0 {
                        assert_eq!(result, reader.answer(&text, &request), "{text:?}");
                    }
                    if let Some(record) = result.record(&text, &request, Some(s.next(20))) {
                        for pick in record.entry.picks {
                            assert_eq!(Some(&pick), Pick::decode(&pick.encode()).as_ref());
                        }
                    }
                }
            });
        }
    });
}
