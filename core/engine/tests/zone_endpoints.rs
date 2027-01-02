#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;
use support::{engine, request_without_buttons as request};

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

#[test]
fn source_zone_follows_the_complete_clock_and_date() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2027-01-05T17:00:00Z".parse().unwrap();
    for (query, expected) in [
        ("Friday 5 pm in Berlin to New York", "2027-01-08T16:00:00Z"),
        ("5 pm Friday in Berlin to New York", "2027-01-08T16:00:00Z"),
        (
            "5 pm Friday in Eastern time to Tokyo",
            "2027-01-08T22:00:00Z",
        ),
        ("5 pm Friday to Eastern", "2027-01-09T01:00:00Z"),
        ("5 pm Friday to Eastern time", "2027-01-09T01:00:00Z"),
        ("5 pm Friday in Berlin", "2027-01-09T01:00:00Z"),
        ("5 pm Friday+2 hours in UTC", "2027-01-09T03:00:00Z"),
        ("5 pm Friday in UTC+2 to UTC", "2027-01-08T15:00:00Z"),
        ("3pm in UTC+2 to UTC", "2027-01-05T13:00:00Z"),
        ("3pm in UTC-03:30 to UTC", "2027-01-05T18:30:00Z"),
        ("3pm in UTC+2", "2027-01-05T23:00:00Z"),
    ] {
        let answer = e.answer(query, &r);
        let row = answer.answers.first().unwrap();
        assert!(
            row.copies.iter().any(|copy| copy.text == expected),
            "{query} gave {} {:?}",
            row.text,
            answer.parsed
        );
        if query.ends_with("to New York") {
            assert_eq!(row.text, "January 8, 2027, 11:00 am New York");
        }
        if query.starts_with("5 pm Friday to Eastern") {
            assert_eq!(row.text, "January 8, 2027, 8:00 pm Eastern");
        }
        if query == "3pm in UTC+2 to UTC" {
            assert_eq!(row.text, "January 5, 2027, 1:00 pm UTC");
        }
        let line = answer.parsed.unwrap();
        if let Some((source, _)) = query.split_once(" to ")
            && source.contains(" pm Friday")
        {
            assert_eq!(
                line.segments.first().unwrap().source.text(query),
                Some(source)
            );
        }
        assert_eq!(
            e.answer(&line.text, &r).answers,
            answer.answers,
            "{}",
            line.text
        );
    }
}

#[test]
fn device_time_zones_can_be_fixed_offsets() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    for zone in ["GMT+05:30", "UTC+05:30", "UT+05:30", "+05:30"] {
        r.zone = zone.into();
        let a = e.answer("now in UTC", &r);
        assert_eq!(a.error, None, "{zone}");
        assert!(
            a.answers
                .first()
                .unwrap()
                .copies
                .iter()
                .any(|copy| copy.text == "2026-12-30T05:36:00Z")
        );
    }
}
