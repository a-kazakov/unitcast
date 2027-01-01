#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;

#[test]
fn a_trailing_zone_marker_supplies_the_clock_source() {
    let e = support::engine(&["en"], "en");
    let r = support::request("en");
    for (query, expected) in [
        ("time until 3 pm in Tokyo time", "24 min"),
        (
            "3 pm in Tokyo time + 2 hours",
            "December 30, 2026, 12:00 am Pacific",
        ),
        (
            "3 pm in Tokyo time to New York",
            "December 30, 2026, 1:00 am New York",
        ),
    ] {
        let a = e.answer(query, &r);
        assert_eq!(
            a.answers.first().map(|row| row.text.as_str()),
            Some(expected),
            "{query} {:?}",
            a.error
        );
        let parsed = a.parsed.unwrap();
        assert_eq!(
            parsed.segments.first().unwrap().source.text(query),
            Some("3 pm in Tokyo time")
        );
        assert_eq!(
            e.answer(&parsed.text, &r).answers,
            a.answers,
            "{}",
            parsed.text
        );
    }
}

#[test]
fn a_romanian_interval_remains_a_duration_in_parentheses() {
    let e = support::engine(&["ro"], "en");
    let mut r = support::request("ro");
    r.zone = "Europe/Berlin".into();
    r.now = "2026-12-30T18:00:00Z".parse().unwrap();
    for (query, expected) in [
        ("de la 9 la ora 17", "4 h"),
        ("de la 9:00 la 17:30", "4,25 h"),
        ("de la 1 ianuarie până la 15 martie", "36,5 days"),
        ("între 1 ianuarie și 15 martie", "36,5 days"),
    ] {
        let original = e.answer(query, &r).parsed.unwrap();
        let grouped = e.answer(&format!("({query}) / 2"), &r);
        assert_eq!(
            grouped.answers.first().map(|row| row.text.as_str()),
            Some(expected),
            "{query} {:?}",
            grouped.error
        );
        assert_eq!(
            grouped.parsed.unwrap().text,
            format!("({}) ÷ 2", original.text)
        );
    }
}
