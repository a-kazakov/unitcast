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

#[test]
fn enclosing_arithmetic_can_require_elapsed_clocks() {
    let reader = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2026-12-29T16:00:00Z".parse().unwrap();
    for (query, expected) in [
        ("from 9:00 + 30 minutes until 5 pm in hours", "7.5 h"),
        ("12:00 + 2 hours - 1 pm in minutes", "60 min"),
        ("1:30 + 20 min + 10 min in minutes", "120 min"),
        ("1:30 + 0:30", "2 h"),
        ("1:30 + 0:30 in hours", "2 h"),
        ("9:00 + 1:30 in UTC", "December 29, 2026, 6:30 pm UTC"),
        ("(1:30 + 0:30) / 2", "1 h"),
        ("(1:30 + 0:30) * 2", "4 h"),
        ("10 km in (0:45 + 0:15)", "10 km/h"),
        ("30 min + 9:00 in UTC", "December 29, 2026, 5:30 pm UTC"),
        ("9:00 + 30 min in UTC", "December 29, 2026, 5:30 pm UTC"),
        ("30 min + 9:00", "December 29, 2026, 9:30 am Pacific"),
        ("(30 min + 9:00) in minutes", "570 min"),
    ] {
        check(&reader, &r, query, expected);
    }
}

#[test]
fn a_break_does_not_turn_the_endpoints_into_elapsed_fields() {
    let reader = engine(&["en"], "en");
    let r = request("en");
    for period in ["9:00 - 17:00", "9:00 to 17:00", "9 am to 5 pm"] {
        for pause in ["0:30", "(0:30)", "((0:30))", "30 min"] {
            check(
                &reader,
                &r,
                &format!("{period} - {pause} in hours"),
                "7.5 h",
            );
        }
    }
    for q in ["2h30m - (0:30)", "2h30m - ((0:30))", "2h30m - 0:30"] {
        check(&reader, &r, q, "2 h");
    }
}

#[test]
fn combining_breaks_preserves_a_finished_interval() {
    let reader = engine(&["en"], "en");
    let r = request("en");
    for period in ["9:00 - 17:00", "9:00 to 17:00", "9 am to 5 pm"] {
        check(
            &reader,
            &r,
            &format!("{period} - (0:30 + 0:15) in hours"),
            "7.25 h",
        );
    }
    for (q, answer) in [
        ("2h + 0:30 + 0:30", "3 h"),
        ("1:30 + 30 min + 0:30", "2.5 h"),
        (
            "9 am + 30 min + 0:30",
            "December 29, 2026, 10:00 am Pacific",
        ),
    ] {
        check(&reader, &r, q, answer);
    }
}

#[test]
fn a_clock_in_a_break_takes_priority_over_a_completed_endpoint() {
    let reader = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2026-12-30T01:00:00Z".parse().unwrap();
    for period in ["now - 9:00", "now - (9:00)", "17:00 Pacific - 9:00"] {
        for pause in ["0:30 + 0:15", "0:30 + 15 min", "30 min + 0:15"] {
            let line = format!("{period} - ({pause})");
            check(&reader, &r, &format!("{line} in hours"), "7.25 h");
            check(&reader, &r, &format!("{line} in minutes"), "435 min");
            check(&reader, &r, &line, "435 min");
        }
    }
}

#[test]
fn a_shifted_hour_marker_is_distinct_from_an_hour_in_a_rate() {
    let r = request("en");
    for pair in [["sw", "en"], ["en", "sw"]] {
        let reader = engine(&pair, "en");
        for unit in ["km/saa", "km/h"] {
            check(
                &reader,
                &r,
                &format!("kilomita 10 kwa (1:30) kwenda {unit}"),
                "6.67 km/h",
            );
        }
        assert!(reader.answer("saa 3 leo - 10:00", &r).error.is_some());
    }
}

#[test]
fn a_moment_destination_can_require_a_subtracted_duration() {
    let reader = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2026-12-29T16:00:00Z".parse().unwrap();
    for (q, expected) in [
        ("now - 0:30 in unix", "1798558200"),
        ("now - (0:30) in unix", "1798558200"),
        (
            "now - 0:30 + 15 min in UTC",
            "December 29, 2026, 3:45 pm UTC",
        ),
        ("now - 0:30 + 15 min in unix", "1798559100"),
        ("now - 0:30 in hours", "7.5 h"),
        ("now - 0:30 in UTC", "December 29, 2026, 3:30 pm UTC"),
        ("now - (0:30) in UTC", "December 29, 2026, 3:30 pm UTC"),
        (
            "12:00 UTC - 0:30 in Tokyo",
            "December 29, 2026, 8:30 pm Tokyo",
        ),
        (
            "12:00 UTC - (0:30) in Tokyo",
            "December 29, 2026, 8:30 pm Tokyo",
        ),
        (
            "12:00 UTC - 1:30 in Tokyo",
            "December 29, 2026, 7:30 pm Tokyo",
        ),
        ("12:00 UTC - 9:00 UTC in hours", "3 h"),
    ] {
        check(&reader, &r, q, expected);
    }
}

#[test]
fn a_moment_target_applies_to_the_entire_chain_of_shifts() {
    let reader = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2026-12-29T16:00:00Z".parse().unwrap();
    for line in [
        "(now - 0:30) - 0:15",
        "now - (0:30 + 0:15)",
        "now - (30 min + 0:15)",
        "now - (0:30 + 15 min)",
        "8 am - 0:30 - 0:15",
        "now minus 0:30 minus 0:15",
        "now - 0:30 - 0:15",
        "(16:00 UTC - 0:30) - 0:15",
    ] {
        check(
            &reader,
            &r,
            &format!("{line} in UTC"),
            "December 29, 2026, 3:15 pm UTC",
        );
        check(&reader, &r, &format!("{line} in unix"), "1798557300");
    }
}
