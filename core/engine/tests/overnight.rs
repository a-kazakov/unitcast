#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;
use support::{engine, request};

fn check(now: &str, cases: &[(&str, &str)]) {
    let reader = engine(&["en"], "en");
    let mut r = request("en");
    r.now = now.parse().unwrap();
    for &(query, expected) in cases {
        let result = reader.answer(query, &r);
        assert_eq!(
            result.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}: {:?}",
            result.error
        );
        let printed = result.parsed.unwrap().text;
        let again = reader.answer(&printed, &r);
        assert_eq!(
            again.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{printed}: {:?}",
            again.error
        );
    }
}

#[test]
fn the_end_is_the_first_matching_clock_on_or_after_the_start() {
    // It is already Wednesday in Tokyo, still Tuesday in New York.
    check(
        "2026-12-29T16:00:00Z",
        &[
            ("10 pm in Eastern time to 6 am in Eastern time", "8 h"),
            ("from 10 pm in Eastern time to 6 am in Pacific time", "11 h"),
            ("10 am New York to 9 am Los Angeles in hours", "2 h"),
            ("10 am New York to 7 am Los Angeles in hours", "0 h"),
            ("11 pm Tokyo to 1 am New York in hours", "16 h"),
            ("10 pm New York to 9 am Tokyo in hours", "21 h"),
            ("10 pm to 6 am", "8 h"),
        ],
    );
}

#[test]
fn a_date_or_weekday_does_not_become_an_overnight_clock() {
    check(
        "2026-12-29T16:00:00Z",
        &[
            (
                "Monday 10 pm New York to Monday 6 am New York in hours",
                "152 h",
            ),
            (
                "January 4, 2027 10 pm New York to January 4, 2027 6 am New York in hours",
                "−16 h",
            ),
        ],
    );
}

#[test]
fn the_local_ending_date_can_change_the_offset() {
    check(
        "2027-03-13T16:00:00Z",
        &[
            ("10 pm New York to 6 am New York in hours", "7 h"),
            ("10 pm New York to 2:30 am New York in hours", "4.5 h"),
        ],
    );
    check(
        "2027-11-06T16:00:00Z",
        &[
            ("10 pm New York to 6 am New York in hours", "9 h"),
            ("10 pm New York to 1:30 am New York in hours", "3.5 h"),
        ],
    );
}
