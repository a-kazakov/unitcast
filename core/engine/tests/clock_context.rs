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

#[test]
fn a_date_supplies_context_for_a_clock_after_a_relation() {
    let e = support::engine(&["en"], "en");
    let r = support::request("en");
    for (query, expected) in [
        ("2027-01-01 at 17:00", "January 1, 2027, 5:00 pm Pacific"),
        ("2027-01-01 17:00", "January 1, 2027, 5:00 pm Pacific"),
        ("01/05/2027 at 12:30", "January 5, 2027, 12:30 pm Pacific"),
        ("01/05/2027 12:30", "January 5, 2027, 12:30 pm Pacific"),
        (
            "January 5, 2027 at 12:30",
            "January 5, 2027, 12:30 pm Pacific",
        ),
        (
            "2027-01-01 at 17:00 in Tokyo",
            "January 2, 2027, 10:00 am Tokyo",
        ),
    ] {
        let a = e.answer(query, &r);
        assert_eq!(
            a.answers.first().map(|row| row.text.as_str()),
            Some(expected),
            "{query} {:?}",
            a.error
        );
    }
    assert!(e.answer("2027-01-01 at 25:00", &r).error.is_some());
}

#[test]
fn elapsed_fields_can_form_a_sum_or_a_rate() {
    let e = support::engine(&["en"], "en");
    let r = support::request("en");
    for (query, expected) in [
        ("1:30 + 30 min in minutes", "120 min"),
        ("(1:30 + 30 min) in minutes", "120 min"),
        ("1:30 - 30 min in minutes", "60 min"),
        ("1:30 + 30 min + 2 h in seconds", "14,400 s"),
        ("(0:00:01.5 + 30 min + 2 h) in seconds", "9,001.5 s"),
        ("1:30 + 30 min + (2 h + 30 min) in minutes", "270 min"),
        ("1:30 + 30 min - 2 h + 1 h in minutes", "60 min"),
        ("1:30 + 30 min - 1:00 in seconds", "3,600 s"),
        (
            "1:30 + 30 min + 2 h in Tokyo",
            "December 29, 2026, 9:00 pm Tokyo",
        ),
        ("1:30 divided by 2", "45 min"),
        ("5 km per 0:30", "10 km/h"),
        ("1:30 + 30 min", "December 29, 2026, 2:00 am Pacific"),
    ] {
        let a = e.answer(query, &r);
        assert_eq!(
            a.answers.first().map(|row| row.text.as_str()),
            Some(expected),
            "{query} {:?} {:?}",
            a.error,
            a.parsed
        );
    }
}

#[test]
fn a_full_zone_suffix_survives_a_word_shared_with_intervals() {
    for (language, query) in [
        ("az", "Tokio vaxtı ilə 15:00"),
        ("uz", "Tokio vaqti bilan 15:00"),
        ("uz", "Токио вақти билан 15:00"),
        ("ky", "Токио убактысы менен 15:00"),
    ] {
        let r = support::request(language);
        for languages in [vec![language], vec!["en", language], vec![language, "en"]] {
            let e = support::engine(&languages, "en");
            let a = e.answer(query, &r);
            assert!(
                a.answers.first().is_some_and(|row| row
                    .copies
                    .iter()
                    .any(|copy| copy.text == "2026-12-30T06:00:00Z")),
                "{query} {languages:?} {:?} {:?}",
                a.error,
                a.parsed
            );
        }
    }
}

#[test]
fn a_rate_factor_is_not_a_shifted_hour_marker() {
    for active in [["sw", "en"], ["en", "sw"]] {
        let reader = support::engine(&active, "en");
        let request = support::request("en");
        for unit in ["km/saa", "km/h"] {
            let text = format!("kilomita 10 kwa (1:30) kwenda {unit}");
            let answer = reader.answer(&text, &request);
            assert_eq!(
                answer.answers.first().map(|a| a.text.as_str()),
                Some("6.67 km/h"),
                "{active:?} {text}: {:?}",
                answer.error
            );
        }
        assert!(reader.answer("saa 3 leo - 10:00", &request).error.is_some());
    }
}

#[test]
fn an_adjustment_applies_to_the_wait_for_the_next_local_clock() {
    let reader = support::engine(&["en"], "en");
    let mut r = support::request("en");
    for (now, expected) in [
        ("2026-12-29T12:00:00Z", "20 h"),
        ("2026-12-29T04:00:00Z", "4 h"),
    ] {
        r.now = now.parse().unwrap();
        for query in [
            "time until 3 pm in Tokyo time + 2 hours",
            "time until 5 pm in Tokyo time",
        ] {
            let a = reader.answer(query, &r);
            assert_eq!(
                a.answers.first().map(|a| a.text.as_str()),
                Some(expected),
                "{query} {now}: {:?}",
                a.error
            );
            let printed = a.parsed.unwrap().text;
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
}

#[test]
fn an_adjustment_to_a_date_belongs_to_the_endpoint() {
    let reader = support::engine(&["en"], "en");
    let mut r = support::request("en");
    r.now = "2026-12-29T04:00:00Z".parse().unwrap();
    let answer = reader.answer("time until tomorrow + 2 hours", &r);
    assert_eq!(answer.answers.first().map(|a| a.text.as_str()), Some("6 h"));
}

#[test]
fn a_clock_adjusting_a_countdown_measures_elapsed_time() {
    let reader = support::engine(&["en"], "en");
    let mut r = support::request("en");
    r.now = "2026-12-29T04:00:00Z".parse().unwrap();
    for place in ["Tokyo time", "in Tokyo time"] {
        for (sign, expected) in [("+", "150 min"), ("-", "90 min")] {
            for duration in ["0:30", "30 min"] {
                let text = format!("time until 3 pm {place} {sign} {duration}");
                let answer = reader.answer(&text, &r);
                assert_eq!(
                    answer.answers.first().map(|a| a.text.as_str()),
                    Some(expected),
                    "{text}: {:?}",
                    answer.error
                );
                let printed = answer.parsed.unwrap().text;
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
    }
}

#[test]
fn a_named_start_keeps_the_endpoint_on_the_same_day() {
    let reader = support::engine(&["en"], "en");
    let mut r = support::request("en");
    for now in ["2026-12-29T15:00:00Z", "2026-12-29T23:00:00Z"] {
        r.now = now.parse().unwrap();
        for relation in ["until", "to"] {
            let query =
                format!("from 9 am Eastern time {relation} 5 pm Eastern time - 30 min in hours");
            let answer = reader.answer(&query, &r);
            assert_eq!(
                answer.answers.first().map(|a| a.text.as_str()),
                Some("7.5 h"),
                "{query} {now}: {:?}",
                answer.error
            );
        }
    }
}

#[test]
fn an_explicit_current_moment_and_a_grouped_clock_keep_the_countdown() {
    let reader = support::engine(&["en"], "en");
    let mut r = support::request("en");
    r.now = "2026-12-29T12:00:00Z".parse().unwrap();
    for opening in [
        "from now until",
        "from now to",
        "now until",
        "now to",
        "hours until",
    ] {
        for (endpoint, expected) in [
            ("3 pm in Tokyo time", "18 h"),
            ("3 pm in Tokyo time + 2 hours", "20 h"),
            ("2 hours + 3 pm in Tokyo time", "20 h"),
            ("(3 pm in Tokyo time) + 2 hours", "20 h"),
            ("(3 pm in Tokyo time + 2 hours)", "20 h"),
        ] {
            let text = format!("{opening} {endpoint}");
            let answer = reader.answer(&text, &r);
            assert_eq!(
                answer.answers.first().map(|a| a.text.as_str()),
                Some(expected),
                "{text}: {:?}",
                answer.error
            );
        }
    }
}

#[test]
fn a_zone_conversion_inside_a_work_interval_cannot_return_a_negative_wait() {
    let reader = support::engine(&["en"], "en");
    let mut r = support::request("en");
    r.now = "2026-12-29T23:00:00Z".parse().unwrap();
    for opening in ["from ", ""] {
        let text =
            format!("{opening}10 pm Eastern time until 6 am in Eastern time - 30 min in hours");
        let answer = reader.answer(&text, &r);
        assert!(
            answer.error.is_some()
                || answer.answers.first().map(|a| a.text.as_str()) == Some("7.5 h"),
            "{text}: {:?}",
            answer.parsed
        );
    }
}
