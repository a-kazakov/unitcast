#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;
use support::{engine, request};

#[test]
fn an_elapsed_clock_keeps_the_fraction_written_in_its_last_field() {
    let reader = engine(&["en"], "en");
    let r = request("en");
    for (query, expected) in [
        ("(5 seconds + 0:00:01.25) in seconds", "6.25 s"),
        ("(5 seconds - 0:00:01.25) in seconds", "3.75 s"),
        ("(1 second + 0:00:00.000000001) in seconds", "1.000000001 s"),
        ("(5 seconds + 1:02:03.125) in seconds", "3,728.125 s"),
    ] {
        let result = reader.answer(query, &r);
        assert_eq!(
            result.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}: {:?}",
            result.error
        );
        let printed = result.parsed.unwrap().text;
        assert_eq!(
            reader
                .answer(&printed, &r)
                .answers
                .first()
                .map(|a| a.text.as_str()),
            Some(expected),
            "{printed}"
        );
    }
}

#[test]
fn weekdays_roll_forward_only_if_the_second_instant_is_earlier() {
    let reader = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2026-12-29T16:00:00Z".parse().unwrap();
    for (query, expected) in [
        (
            "Monday 10 am New York to Monday 9 am Los Angeles in hours",
            "2 h",
        ),
        (
            "Monday 10 am New York to Monday 7 am Los Angeles in hours",
            "0 h",
        ),
        (
            "Monday 9 am Los Angeles to Monday 10 am New York in hours",
            "166 h",
        ),
    ] {
        let result = reader.answer(query, &r);
        assert_eq!(
            result.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}: {:?}",
            result.error
        );
        let printed = result.parsed.unwrap().text;
        assert_eq!(
            reader
                .answer(&printed, &r)
                .answers
                .first()
                .map(|a| a.text.as_str()),
            Some(expected),
            "{printed}"
        );
    }
}
