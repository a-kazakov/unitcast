#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]
mod support;
use support::{engine, request};

#[test]
fn the_next_clock_reading_is_chosen_in_its_own_zone() {
    let engine = engine(&["en"], "en");
    // 21:36 in Los Angeles, already 14:36 in Tokyo and 06:36 in Paris.
    let request = request("en");
    for (query, expected) in [
        ("time until 7 am tokyo", "16.4 h"),
        ("time until 4 pm tokyo", "1.4 h"),
        ("days left until 00:30 paris", "0.75 days"),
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

#[test]
fn the_next_local_day_can_cross_a_timezone_transition() {
    let engine = engine(&["en"], "en");
    let mut request = request("en");
    // Saturday at 22:00 in New York. The clock skips one hour before Sunday morning.
    request.now = "2027-03-14T03:00:00Z".parse().unwrap();
    let answer = engine.answer("time until 7 am new york", &request);
    assert_eq!(answer.answers[0].text, "8 h");
}

#[test]
fn a_countdown_uses_the_instant_after_resolving_a_gap_or_fold() {
    let engine = engine(&["en"], "en");
    let mut request = request("en");
    // A skipped 02:30 resolves to 03:30. A repeated 01:30 resolves to
    // its first occurrence, which has passed during the second 01:10.
    for (now, query, expected) in [
        (
            "2027-03-14T07:15:00Z",
            "minutes until 2:30 new york",
            "15 min",
        ),
        (
            "2027-11-07T06:10:00Z",
            "minutes until 1:30 new york",
            "1,460 min",
        ),
    ] {
        request.now = now.parse().unwrap();
        let answer = engine.answer(query, &request);
        assert_eq!(answer.answers[0].text, expected, "{query}");
    }
}
