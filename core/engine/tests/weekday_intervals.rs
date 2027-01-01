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

#[test]
fn weekday_ranges_choose_the_end_relative_to_the_start() {
    let engine = engine(&["en"], "en");
    let mut request = request("en");
    // Tuesday. The next Friday would precede the next Monday.
    request.now = "2026-12-29T16:00:00Z".parse().unwrap();
    for (query, expected) in [
        ("from monday at 9:00 to friday at 17:30 in hours", "104.5 h"),
        ("monday 9:00 to friday 17:30 in minutes", "6,270 min"),
        ("from monday to friday in days", "4 days"),
        ("from monday 9:00 to monday 8:00 in hours", "167 h"),
        ("friday at 17:30 - monday at 9:00 in hours", "−63.5 h"),
        ("next monday 9:00 to this friday 17:30 in hours", "−63.5 h"),
    ] {
        let answer = engine.answer(query, &request);
        assert_eq!(
            answer.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}: {:?}",
            answer.error
        );
        let printed = answer.parsed.unwrap().text;
        assert_eq!(
            engine.answer(&printed, &request).answers[0].text,
            expected,
            "{printed}"
        );
    }
}

#[test]
fn weekdays_roll_forward_in_local_calendar_time() {
    let engine = engine(&["en"], "en");
    let mut request = request("en");
    // In Los Angeles the clocks advance between March 12 and March 15.
    request.now = "2027-03-09T12:00:00Z".parse().unwrap();
    let result = engine.answer("from friday 9:00 to monday 9:00 in hours", &request);
    assert_eq!(result.answers[0].text, "71 h");
}
