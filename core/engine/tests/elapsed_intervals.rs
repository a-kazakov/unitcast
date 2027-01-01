#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;
use support::{engine, request};

fn check(reader: &unitcast::Engine, request: &unitcast::Request, query: &str, expected: &str) {
    let result = reader.answer(query, request);
    assert_eq!(
        result.answers.first().map(|a| a.text.as_str()),
        Some(expected),
        "{query}: {:?}",
        result.error
    );
    let printed = result.parsed.unwrap().text;
    let again = reader.answer(&printed, request);
    assert_eq!(
        again.answers.first().map(|a| a.text.as_str()),
        Some(expected),
        "{printed}: {:?}",
        again.error
    );
}

#[test]
fn an_elapsed_clock_keeps_the_fraction_written_in_its_last_field() {
    let reader = engine(&["en"], "en");
    let r = request("en");
    for (query, expected) in [
        ("(5 seconds + 0:00:01.25) in seconds", "6.25 s"),
        ("(0:00:01.25 + 5 seconds) in seconds", "6.25 s"),
        ("0:00:01.25 - 1 second in seconds", "0.25 s"),
        ("(5 seconds - 0:00:01.25) in seconds", "3.75 s"),
    ] {
        check(&reader, &r, query, expected);
    }
    // The screen rounds long quantities. Their copies keep the full value.
    for (query, digits) in [
        ("(1 second + 0:00:00.000000001) in seconds", "1.000000001"),
        ("(5 seconds + 1:02:03.125) in seconds", "3728.125"),
    ] {
        let result = reader.answer(query, &r);
        let printed = result.parsed.as_ref().unwrap().text.as_str();
        for answer in [&result, &reader.answer(printed, &r)] {
            assert_eq!(
                answer
                    .answers
                    .first()
                    .unwrap()
                    .precise()
                    .pop()
                    .unwrap()
                    .text,
                digits,
                "{query}: {printed}"
            );
        }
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
        check(&reader, &r, query, expected);
    }
}
