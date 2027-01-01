#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]
mod support;
use support::{engine, request};

#[test]
fn a_weekday_and_its_clock_stay_together_before_a_duration_target() {
    let engine = engine(&["en"], "en");
    let mut request = request("en");
    // Monday morning before both endpoints.
    request.now = "2026-12-28T16:00:00Z".parse().unwrap();
    for (query, expected) in [
        ("monday at 9:00 to monday at 17:30 in hours", "8.5 h"),
        ("friday at 17:30 - monday at 9:00 in hours", "104.5 h"),
        ("monday 9:00 to friday 17:30 in minutes", "6,270 min"),
    ] {
        let answer = engine.answer(query, &request);
        assert_eq!(answer.answers[0].text, expected, "{query}");
        let printed = answer.parsed.unwrap().text;
        assert_eq!(
            engine.answer(&printed, &request).answers[0].text,
            expected,
            "{printed}"
        );
    }
}
