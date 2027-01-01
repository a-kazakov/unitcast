#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;
use support::{engine, request};

#[test]
fn now_ends_a_range_after_a_zoned_time() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2026-01-01T17:00:00Z".parse().unwrap();
    for (query, expected) in [
        ("9 am paris to now", "9 h"),
        ("from 9 am paris to now", "9 h"),
        ("jan 1 2026 9:00 utc to now", "8 h"),
    ] {
        let a = e.answer(query, &r);
        assert_eq!(a.error, None, "{query}");
        assert_eq!(
            a.answers.first().map(|v| v.text.as_str()),
            Some(expected),
            "{query} {:?}",
            a.parsed.map(|v| v.text)
        );
    }
}
