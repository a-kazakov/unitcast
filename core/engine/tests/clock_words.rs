#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::*;
use unitcast::Reason;

fn assert_error(languages: &[&str], text: &str) {
    let a = engine(languages, "en").answer(text, &request("en"));
    let error = a.error.unwrap();
    assert!(a.answers.is_empty(), "{text}");
    assert!(
        matches!(
            error.reason,
            Reason::IncompatibleUnits
                | Reason::UnknownWord
                | Reason::InvalidNumber
                | Reason::MissingOperator
                | Reason::Syntax
        ) && error.span.text(text).is_some_and(|s| !s.is_empty()),
        "{text} {error:?}"
    );
}

#[test]
fn a_zone_cannot_make_a_scalar_plus_a_moment_valid() {
    for query in [
        "1 + 15:00 in Seattle in London",
        "1 + 15:00 in Seattle what time in London",
    ] {
        assert_error(&["en"], query);
    }
}

#[test]
fn a_written_duration_keeps_its_unit_before_an_implicit_smaller_part() {
    let e = engine(&["am"], "en");
    let r = request("en");
    let a = e.answer("1:30 ሰዓት - 1 ሰዓት 25", &r);
    assert_eq!(a.parsed.unwrap().text, "1.5 hours − (1 hour + 25 minutes)");
    assert_eq!(a.answers[0].text, "5 min");
}

#[test]
fn a_shift_can_start_with_a_relative_date() {
    let r = request("en");
    let e = engine(&["en"], "en");
    let shifted = e.answer("from 2 weeks ago 3 hours", &r);
    assert!(
        shifted
            .parsed
            .unwrap()
            .text
            .ends_with(" − 2 weeks + 12:00 am Pacific + 3 hours")
    );
    let am = engine(&["am"], "en");
    let d = am.answer("ከሁለት ሳምንት በፊት 3 ሰዓት", &r);
    assert!(
        d.parsed
            .unwrap()
            .text
            .ends_with(" − 2 weeks + 12:00 am Pacific + 3 hours")
    );
}

#[test]
fn a_place_after_an_elapsed_clock_applies_to_the_relative_moment() {
    let r = request("en");
    let e = engine(&["en"], "en");
    let expected = e
        .answer("in 2 days 15:00 in Tokyo", &r)
        .parsed
        .unwrap()
        .text;
    assert!(expected.ends_with(" + (2 days + 15 hours)) at time zone Tokyo"));
    for text in ["in 2 days 15:00 Tokyo", "in 2 days 15:00 Tokyo time"] {
        assert_eq!(e.answer(text, &r).parsed.unwrap().text, expected);
    }
    let ar = engine(&["ar"], "en");
    assert_eq!(
        ar.answer("بعد يومين 15:00 بتوقيت طوكيو", &r)
            .parsed
            .unwrap()
            .text,
        expected
    );
    let zu = engine(&["zu"], "en");
    let a = zu.answer("emva kwezinsuku ezi-3 15:00 isikhathi saseGoli", &r);
    assert!(
        a.parsed
            .unwrap()
            .text
            .ends_with(" + (3 days + 15 hours)) at time zone Johannesburg")
    );
    assert_eq!(
        e.answer("in 2 days 3 pm in Tokyo", &r).answers[0].text,
        e.answer("in 2 days at 3 pm in Tokyo", &r).answers[0].text,
    );
}

#[test]
fn a_numbered_days_ordinal_is_not_another_languages_year_unit() {
    for code in ["id", "ms", "vi"] {
        for active in [["en", code], [code, "en"]] {
            let e = engine(&active, "en");
            for text in ["5th of january 2027", "jan 5th, 2027"] {
                let a = e.answer(text, &request("en"));
                assert_eq!(a.parsed.unwrap().text, "January 5, 2027");
                assert!(a.readings.is_empty(), "{active:?} {text}: {:?}", a.readings);
            }
        }
    }
}

#[test]
fn a_form_marking_a_target_can_follow_a_zero_divisor() {
    let e = engine(&["en", "lv"], "en");
    let r = request("en");
    let source = "(5 pm - 9 am) / 0";
    let buttons = e.answer(source, &r).buttons.unwrap();
    assert!(
        buttons
            .iter()
            .any(|b| b.key == "minute" && b.text == "minutes")
    );
    let converted = e.answer(&format!("{source} minutes"), &r);
    assert_eq!(converted.answers[0].text, "∞ min");
    for (text, expected) in [
        ("8 h / 0 minutes", "8 hours ÷ 0 → minutes"),
        ("8 h / 2 minutes", "8 hours ÷ 2 minutes"),
        ("5 m / 0 minutes", "5 meters ÷ 0 minutes"),
        ("8 h - 0 minutes", "8 hours − 0 minutes"),
        ("8 h / 0 min", "8 hours ÷ 0 minutes"),
    ] {
        assert_eq!(e.answer(text, &r).parsed.unwrap().text, expected);
    }
}

#[test]
fn a_calendar_difference_offers_its_exact_fraction_in_weeks() {
    for (code, text) in [
        ("az", "yanvarın 1-nə neçə həftə qalıb"),
        ("tr", "1 ocağa kaç hafta kaldı"),
    ] {
        let e = engine(&[code], "en");
        let mut r = request(code);
        r.now = "2026-12-30T18:00:00Z".parse().unwrap();
        let a = e.answer(text, &r);
        assert_eq!(
            a.parsed.unwrap().text,
            "January 1, 2027 − December 30, 2026 → weeks"
        );
        assert_eq!(a.answers[0].exact.as_ref().unwrap().text, "2/7 weeks");
        assert!(a.answers[0].copies.iter().any(|c| c.text == "2/7"));
    }
}

#[test]
fn a_relative_case_ending_does_not_multiply_an_unrelated_amount() {
    let e = engine(&["uz"], "en");
    let r = request("uz");
    let phrase = "ikki haftadan so'ng";
    assert!(
        e.answer(phrase, &r)
            .parsed
            .unwrap()
            .text
            .ends_with(" + 2 weeks")
    );
    for prefix in ["82405", "ikki yuz ming so'm"] {
        let text = format!("{prefix} {phrase}");
        let error = e.answer(&text, &r).error.unwrap();
        assert_eq!(error.reason, Reason::MissingOperator);
        assert_eq!(error.span.text(&text), Some("ikki"));
    }
}

#[test]
fn an_operator_after_a_complete_clock_is_unfinished_even_with_a_second_language() {
    let text = "Mar 14, 2027 at 3 am -";
    for active in [["en", "de"], ["de", "en"]] {
        let error = engine(&active, "en")
            .answer(text, &request("en"))
            .error
            .unwrap();
        assert_eq!(error.reason, Reason::Incomplete);
        assert_eq!(error.span.text(text), Some("-"));
    }
}

#[test]
fn a_clock_question_cannot_make_an_oversized_hour_valid() {
    for (code, text) in [
        ("ko", "도쿄 시간 오후 33185시"),
        ("az", "Qahirə vaxtı ilə axşam saat 87566"),
        ("zh", "北京时间下午66234点30分"),
        ("ru", "68520 pm по Токио"),
        ("ru", "64175 часов 30 минут по Лондону"),
    ] {
        let error = engine(&[code], "en")
            .answer(text, &request(code))
            .error
            .unwrap();
        assert!(
            error.span.text(text).is_some_and(|s| !s.is_empty()),
            "{text}"
        );
    }
}

#[test]
fn a_clock_or_zone_marker_can_introduce_a_calendar_destination() {
    for (code, query, target) in [
        (
            "de",
            "vor 3 Tagen Uhrzeit in Tokio",
            "− 3 days + 0:00 Pacific) at time zone Tokyo",
        ),
        (
            "de",
            "in 3 Tagen wie spät ist es in Tokio",
            "+ 3 days + 0:00 Pacific) at time zone Tokyo",
        ),
        (
            "et",
            "nädala pärast kellaaeg Berliinis",
            "+ 1 week + 0:00 Pacific) at time zone Berlin",
        ),
        (
            "fr",
            "15 janvier 2026 quelle heure est-il à Tokyo",
            "2026, 0:00 Pacific at time zone Tokyo",
        ),
        ("et", "15.01.2026 kell New Yorgis", "at time zone New York"),
        (
            "sk",
            "o týždeň čas v Košiciach",
            "+ 1 week + 0:00 Pacific) at time zone Košice",
        ),
    ] {
        let response = engine(&[code], "en").answer(query, &request(code));
        let parsed = response.parsed.unwrap().text;
        assert!(parsed.ends_with(target), "{query}: {parsed}");
    }
}

#[test]
fn a_question_can_give_the_destination_of_a_relative_date() {
    for (code, question, arrow) in [
        (
            "sr",
            "sljedeći petak koliko je sati u Čikagu",
            "sljedeći petak → Čikagu",
        ),
        (
            "ar",
            "يوم الاثنين القادم كم الساعة في نيويورك",
            "يوم الاثنين القادم → نيويورك",
        ),
        (
            "cs",
            "za 3 dny kolik je hodin ve Varšavě",
            "za 3 dny → Varšavě",
        ),
    ] {
        let e = engine(&[code], "en");
        let r = request(code);
        let response = e.answer(question, &r);
        let explicit = e.answer(arrow, &r);
        assert!(!response.answers.is_empty(), "{question}");
        assert_eq!(response.answers, explicit.answers, "{question}");
    }
}

#[test]
fn a_pair_of_range_markers_identifies_the_language_even_with_a_shared_opening() {
    for (code, query) in [("uz", "9 dan 17 gacha"), ("tr", "9'dan 17:30'a kadar")] {
        for active in [[code, "en"], ["en", code]] {
            let a = engine(&active, "en").answer(query, &request(code));
            assert_eq!(a.languages, [code], "{active:?} {query}");
        }
    }
}

#[test]
fn an_optional_suffix_on_elapsed_time_adds_no_language_evidence() {
    let e = engine(&["tr"], "tr");
    let r = request("tr");
    let duration = e.answer("628:30'a kadar", &r);
    assert_eq!(duration.parsed.unwrap().text, "628 dakika + 30 saniye");
    assert!(duration.languages.is_empty());
    let deadline = e.answer("8:30'a kadar", &r);
    assert!(deadline.parsed.unwrap().text.contains('−'));
    assert_eq!(deadline.languages, ["tr"]);
}

#[test]
fn clock_markers_and_implicit_relative_counts_do_not_create_unit_choices() {
    for (language, text) in [
        ("sv", "kl 15:00 i Tokyo"),
        ("et", "kuu aja pärast"),
        ("et", "kuu aega tagasi"),
        ("ml", "3 ദിവസം കഴിഞ്ഞ്"),
        ("ml", "3 ദിവസം മുമ്പ്"),
        ("ml", "ജനുവരി 1 മുതൽ മാർച്ച് 15 വരെ 2028 ൽ എത്ര ദിവസം"),
    ] {
        for active in [vec![language], vec![language, "en"], vec!["en", language]] {
            let answer = engine(&active, "en").answer(text, &request(language));
            assert!(answer.error.is_none(), "{text} {:?}", answer.error);
            assert!(answer.menus.is_empty(), "{text} {:?}", answer.menus);
            assert!(answer.readings.is_empty(), "{text} {:?}", answer.readings);
        }
    }
}

#[test]
fn the_second_field_of_a_duration_does_not_offer_a_time_of_day() {
    for language in ["es", "af", "fr", "bs"] {
        let e = engine(&[language, "en"], "en");
        let answer = e.answer("1 h 30 min", &request("en"));
        assert_eq!(answer.parsed.unwrap().text, "1 hour + 30 minutes");
        assert!(answer.menus.is_empty(), "{language} {:?}", answer.menus);
        assert!(
            answer.readings.is_empty(),
            "{language} {:?}",
            answer.readings
        );
    }
}

#[test]
fn a_connector_between_two_zones_is_not_a_weekday_abbreviation() {
    let text = "3 pm Palmas to London";
    for active in [["fi", "en"], ["en", "fi"]] {
        let e = engine(&active, "en");
        let answer = e.answer(text, &request("en"));
        assert!(answer.parsed.unwrap().text.ends_with("at time zone London"));
        assert!(answer.menus.is_empty(), "{active:?} {:?}", answer.menus);
        assert_eq!(answer.readings.len(), 1, "{active:?} {:?}", answer.readings);
    }
}

#[test]
fn a_written_part_is_preferred_to_scaling_an_implicit_one() {
    let e = engine(&["az", "en"], "en");
    let mut r = request("en");
    for text in ["1 h 30 min", "1h30min", "1 saat 30 min"] {
        let a = e.answer(text, &r);
        assert_eq!(a.parsed.unwrap().text, "1 hour + 30 minutes", "{text}");
        assert_eq!(a.answers[0].text, "1.5 h");
    }
    let text = "1 h 30 min in h";
    let a = e.answer(text, &r);
    assert_eq!(a.answers[0].text, "1.5 h");
    let menu = a
        .menus
        .iter()
        .find(|m| m.span.text(text) == Some("min"))
        .unwrap();
    let scale = menu.options.iter().find(|o| o.name == "30,000").unwrap();
    r.picks.push(unitcast::Pick {
        start: menu.span.start,
        end: menu.span.end,
        reading: scale.reading.clone(),
        default: false,
    });
    assert_eq!(e.answer(text, &r).answers[0].text, "501 h");
}

#[test]
fn a_unit_reading_can_survive_a_higher_ranked_scale() {
    let e = engine(&["az", "en"], "en");
    let reference = engine(&["en"], "en");
    let r = request("en");
    for text in [
        "90 min in h",
        "8 h - 45 min",
        "((17:00 - 9:00) - 45 min) * 5 in h",
        "in 90 min in Tokyo",
    ] {
        let actual = e.answer(text, &r);
        let expected = reference.answer(text, &r);
        assert!(!actual.answers.is_empty(), "{text} {:?}", actual.error);
        assert_eq!(actual.answers, expected.answers, "{text}");
    }
}

#[test]
fn a_number_word_takes_precedence_over_a_later_languages_unit() {
    let text = "(18:00 - 10:00) / 45 min";
    let r = request("en");
    let e = engine(&["az", "en"], "en");
    let answer = e.answer(text, &r);
    assert_eq!(answer.parsed.unwrap().text, "(6:00 pm − 10:00 am) ÷ 45,000");
    assert_eq!(answer.answers[0].text, "640 ms");
    assert!(
        answer
            .menus
            .iter()
            .any(|menu| menu.span.text(text) == Some("min"))
    );
    let repeated = e.answer("5.5 min/km in min/mi", &r);
    assert_eq!(repeated.answers[0].text, "8.851392");
    let other = engine(&["en", "az"], "en").answer(text, &r);
    assert_eq!(
        other.parsed.unwrap().text,
        "(6:00 pm − 10:00 am) ÷ 45 minutes"
    );
}

#[test]
fn two_clock_intervals_can_use_the_same_language() {
    let text = "(8 am to 4 pm) - (7 am to 3 pm)";
    let e = engine(&["pl", "en"], "en");
    let r = request("en");
    let answer = e.answer(text, &r);
    assert_eq!(answer.answers[0].number, "0");
    assert!(e.answer("8 am to 4 pm", &r).error.is_none());
}

#[test]
fn a_calendar_difference_cannot_be_a_weight_or_a_local_time() {
    for text in [
        "Jan 1, 2027 - Jan 1, 2026 in kg",
        "Jan 1, 2027 - Jan 1, 2026 in Tokyo",
    ] {
        assert_error(&["bs", "en"], text);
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
    let text = "de las 9:00 a las 15:00";
    let e = engine(&["es"], "en");
    let answer = e.answer(text, &request("en"));
    let parsed = answer.parsed.unwrap();
    assert_eq!(parsed.text, "3:00 pm − 9:00 am");
    assert_eq!(parsed.segments[0].source.text(text), Some("15:00"));

    let grouped = e.answer("(mañana a las 15:00) / 41123", &request("en"));
    assert_eq!(grouped.error.unwrap().reason, Reason::IncompatibleUnits);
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

#[test]
fn a_bare_denominator_is_a_unit_even_if_its_name_also_scales_numbers() {
    for active in [["en", "az"], ["az", "en"]] {
        let e = engine(&active, "en");
        let r = request("en");
        assert_eq!(
            e.answer("5 L/min + 5 L", &r).error.unwrap().reason,
            Reason::IncompatibleUnits
        );
        assert_eq!(e.answer("10 mph in min/mi", &r).answers[0].text, "6 min/mi");
        assert_eq!(e.answer("60 L / 12 L/min", &r).answers[0].text, "5 min");
        assert_eq!(
            e.answer("7:30 min/mi in km/h", &r).answers[0].text,
            "12.87 km/h"
        );
    }
}

#[test]
fn localized_spellings_help_choose_a_unit_over_a_number_word() {
    let e = engine(&["az", "en"], "en");
    for (text, answer) in [
        ("4.7 GB / 10 min in Mbps", "62.67 Mbps"),
        ("320 kbps * 4 min in MB", "9.6 MB"),
        ("90 deg - 21 min", "89.65°"),
        ("60 deg / 5 min", "12 °/min"),
    ] {
        assert_eq!(
            e.answer(text, &request("en")).answers[0].text,
            answer,
            "{text}"
        );
    }
}

#[test]
fn only_a_date_connector_can_join_a_day_to_a_month() {
    let e = engine(&["en", "es"], "en");
    let r = request("en");
    assert_eq!(
        e.answer("1 for Nov", &r).error.unwrap().reason,
        Reason::Syntax
    );
    for text in ["1 of November", "November of 1", "1 de noviembre"] {
        assert_eq!(
            e.answer(text, &r).parsed.unwrap().text,
            "November 1, 2027",
            "{text}"
        );
    }
}

#[test]
fn malformed_values_remain_errors_when_the_language_changes() {
    for (first, text) in [
        ("sl", "2026-13-01T00:00:00Z in unix"),
        ("sl", "2026-12-30T25:00:00Z in Pacific"),
        ("sl", "5 kg in unix"),
        ("sl", "(9 am to 5 pm) in USD"),
        ("zu", "Feb 30, 2027 - Feb 1, 2027 in days"),
    ] {
        assert_error(&[first, "en"], text);
    }
    let e = engine(&["en", "sl"], "en");
    assert_eq!(
        e.answer("2026-13-01T00:00:00Z in unix", &request("en"))
            .error
            .unwrap()
            .reason,
        Reason::InvalidNumber
    );
}

#[test]
fn bare_colon_fields_can_shift_a_clock_or_complete_a_duration() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, expected) in [
        ("9:00 + 1:30", "10.5 h"),
        ("9:00 + 90 min", "December 29, 2026, 10:30 am Pacific"),
        ("9 am + 1:30", "December 29, 2026, 10:30 am Pacific"),
        ("3 hours + 1:30 in minutes", "270 min"),
    ] {
        let result = e.answer(text, &r);
        assert_eq!(
            result.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{text}: {:?}",
            result.error
        );
    }
}
