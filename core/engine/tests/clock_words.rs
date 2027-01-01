#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::*;
use unitcast::Reason;

#[test]
fn a_number_word_takes_precedence_over_a_later_languages_unit() {
    let text = "(18:00 - 10:00) / 45 min";
    let r = request("en");
    let e = engine(&["az", "en"], "en");
    let answer = e.answer(text, &r);
    assert_eq!(answer.parsed.unwrap().text, "(6:00 pm − 10:00 am) ÷ 45,000");
    assert_eq!(answer.answers[0].text, "640 ms");
    assert!(answer.menus.is_empty());
    let other = engine(&["en", "az"], "en").answer(text, &r);
    assert_eq!(
        other.parsed.unwrap().text,
        "(6:00 pm − 10:00 am) ÷ 45 minutes"
    );
}

#[test]
fn two_clock_intervals_cannot_both_depend_on_an_implicit_language_change() {
    let text = "(8 am to 4 pm) - (7 am to 3 pm)";
    let e = engine(&["pl", "en"], "en");
    let r = request("en");
    let error = e.answer(text, &r).error.unwrap();
    assert_eq!(error.reason, Reason::MissingOperator);
    assert_eq!(error.span.text(text), Some("4"));
    assert!(e.answer("8 am to 4 pm", &r).error.is_none());
}

#[test]
fn failed_conversion_preserves_the_original_language() {
    let e = engine(&["bs", "en"], "en");
    let r = request("en");
    for text in [
        "Jan 1, 2027 - Jan 1, 2026 in kg",
        "Jan 1, 2027 - Jan 1, 2026 in Tokyo",
    ] {
        let error = e.answer(text, &r).error.unwrap();
        assert_eq!(error.reason, Reason::Syntax);
        assert_eq!(error.span.text(text), Some("in"));
    }
}

#[test]
fn a_year_before_a_roman_target_is_a_real_number() {
    for (code, text) in [("da", "2026 i romertal"), ("nb", "2026 i romertall")] {
        let e = engine(&["en", code], "en");
        let response = e.answer(text, &request("en"));
        assert_eq!(response.parsed.unwrap().text, "2026 → Roman numerals");
        assert_eq!(response.answers[0].text, "MMXXVI");
        assert!(response.menus.is_empty());
    }
}

#[test]
fn a_bare_clock_can_end_a_range_even_with_an_optional_article() {
    let text = "(mañana a las 15:00) / 41123";
    let e = engine(&["es"], "en");
    let answer = e.answer(text, &request("en"));
    let parsed = answer.parsed.unwrap();
    assert_eq!(
        parsed.text,
        "(December 29, 2026, 3:00 pm Pacific − December 30, 2026) ÷ 41,123"
    );
    assert_eq!(parsed.segments[0].source.text(text), Some("15:00"));
}

#[test]
fn a_scale_word_must_follow_a_number_to_change_a_unit_reading() {
    let e = engine(&["en", "az"], "en");
    let answer = e.answer("2 L/min per 1 hour in gallons", &request("en"));
    assert_eq!(answer.answers[0].text, "31.7 US gal");
    assert!(answer.menus.is_empty());
    let answer = e.answer("5.5 min/km in min/mi", &request("en"));
    assert_eq!(answer.menus.len(), 1);
    assert_eq!(answer.menus[0].span.start, 4);
}

#[test]
fn a_weaker_clock_marker_does_not_displace_an_explicit_duration() {
    let e = engine(&["en", "bs"], "en");
    let answer = e.answer("1 h 30 min", &request("en"));
    assert_eq!(answer.answers[0].text, "1.5 h");
    assert!(answer.menus.is_empty());
}

#[test]
fn a_suffix_sharing_the_unit_word_keeps_its_own_span() {
    for (code, text, expected) in [
        ("ka", "3 დღეში", ["ში", "3", "დღე"]),
        ("ml", "2 ആഴ്ചയ്ക്ക് ശേഷം", ["യ്ക്ക് ശേഷം", "2", "ആഴ്ച"]),
        ("tr", "1 ocak'a kaç gün var", ["1 ocak", "'a", "gün var"]),
        (
            "et",
            "pooleteise tunni pärast",
            ["pärast", "pärast", "pooleteise tunni"],
        ),
    ] {
        let answer = engine(&[code], "en").answer(text, &request(code));
        let parsed = answer.parsed.unwrap();
        let actual: Vec<_> = parsed
            .segments
            .iter()
            .filter_map(|s| s.source.text(text))
            .collect();
        assert_eq!(actual, expected, "{text}");
    }
}

#[test]
fn a_clock_question_does_not_absorb_the_connector_or_the_hour() {
    for (code, text, expected) in [
        ("tr", "saat 9'dan 17'ye kadar", vec!["17", "9"]),
        ("sq", "ora në Moskë", vec!["ora"]),
        ("bg", "часът в Лондон", vec!["часът"]),
    ] {
        let answer = engine(&[code], "en").answer(text, &request(code));
        let parsed = answer.parsed.unwrap();
        let actual: Vec<_> = parsed
            .segments
            .iter()
            .filter_map(|s| s.source.text(text))
            .collect();
        assert_eq!(actual, expected, "{text}");
    }
}
