#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

#[path = "support/pool.rs"]
mod pool;
mod support;
use support::*;
use unitcast::{Engine, Kind, Request, Scores, language_codes};
use unitcast_catalog::Catalog;
use unitcast_parser::{Expr, Operator, Parser, Query};

#[test]
fn both_ends_of_a_yearless_interval_belong_together() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    for date in ["2027-01-10", "2027-04-10", "2027-08-10"] {
        r.now = format!("{date}T12:00:00Z").parse().unwrap();
        for (text, expected) in [
            ("June 15 - March 1 in days", "106 days"),
            ("March 1 to June 15 in days", "106 days"),
            ("January 2 - December 31 in days", "2 days"),
            ("March 1 - February 29 in days", "1 day"),
            ("February 29 - February 28 in days", "1 day"),
            ("January 1, 2026 - January 2, 2027 in days", "−366 days"),
        ] {
            let result = e.answer(text, &r);
            let shown = result.answers.first().map(|a| a.text.as_str());
            assert_eq!(shown, Some(expected), "{date}: {text}, {:?}", result.error);
            let printed = result.parsed.unwrap().text;
            assert_eq!(
                e.answer(&printed, &r).answers[0].text,
                expected,
                "{printed}"
            );
        }
    }
}

#[test]
fn each_calendar_uses_the_same_interval_rule() {
    let catalog = Catalog::load().unwrap();
    let mut failures = vec![];
    for language in language_codes() {
        let data = catalog
            .parser_data(&[language.to_owned()], language)
            .unwrap();
        let month = |m| {
            data.languages[0]
                .calendar
                .months
                .iter()
                .filter(|(_, n)| **n == m)
                .max_by_key(|(name, _)| name.chars().count())
                .unwrap()
                .0
                .clone()
        };
        let text = match language {
            "ja" => "6月15日 - 3月1日".into(),
            "ko" => "6월 15일 - 3월 1일".into(),
            _ => format!("{} 15 - {} 1", month(6), month(3)),
        };
        let r = request(language);
        let query = Query {
            cancelled: None,
            text,
            now: "2027-04-10T12:00:00Z".parse().unwrap(),
            locale: r.locale,
            zone: r.zone,
            zones: r.zones,
            choices: vec![],
            seen: vec![],
            local: Default::default(),
            preferred: Default::default(),
            languages: Default::default(),
        };
        let p = Parser::new(data, unitcast_rules::rules()).unwrap();
        let pair = p.parse(&query).ok().and_then(|parsed| {
            if let Expr::Binary(Operator::Subtract, left, right) = parsed.tree.kind
                && let (Expr::Date(a), Expr::Date(b)) = (left.kind, right.kind)
            {
                return Some((a, b));
            }
            None
        });
        if !pair.is_some_and(|(a, b)| {
            a.year() == b.year() && (a.month(), a.day(), b.month(), b.day()) == (6, 15, 3, 1)
        }) {
            failures.push(format!("{language} {}: {pair:?}", query.text));
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn duration_fields_are_sixtieths_of_the_stated_unit() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (q, expected) in [
        ("7:30 min/mi in km/h", "12.87 km/h"),
        ("10 km at 5:30 min/km in minutes", "55 min"),
        ("25:10 - 9:00 in seconds", "−30,890 s"),
        ("$20/h for 7:45", "155.00 USD"),
        ("1:30 h in minutes", "90 min"),
        ("1:30 min in seconds", "90 s"),
        ("00:00:01.5 h in ms", "1,500 ms"),
    ] {
        let result = e.answer(q, &r);
        let shown = result.answers.first().map(|a| a.text.as_str());
        assert_eq!(shown, Some(expected), "{q}, {:?}", result.error);
    }
}

#[test]
fn weekday_phrases_and_spelled_years_are_not_relative_intervals() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2027-04-12T12:00:00Z".parse().unwrap();
    for (q, expected) in [
        ("next Friday", "Friday, April 23, 2027"),
        ("this Friday", "Friday, April 16, 2027"),
        ("last Friday", "Friday, April 9, 2027"),
        ("2024 June 15", "Saturday, June 15, 2024"),
        ("15th of June 2024", "Saturday, June 15, 2024"),
    ] {
        let result = e.answer(q, &r);
        assert!(
            result.answers.iter().any(|a| a.text == expected),
            "{q} gave {:?} {:?}",
            result.parsed,
            result.error
        );
    }
}

#[test]
fn corrected_connector_preserves_all_place_choices() {
    let r = request("en");
    let first = engine(&["en", "sl"], "en");
    let other = engine(&["sl", "en"], "en");
    for text in [
        "3 pm Columbus in London",
        "3 pm in Portland",
        "3 pm Portland in Birmingham",
    ] {
        let expected = first.answer(text, &r);
        let actual = other.answer(text, &r);
        assert!(actual.many_targets);
        assert_eq!(actual.answers.len(), 2);
        assert_eq!(expected.parsed, actual.parsed);
        assert_eq!(expected.answers, actual.answers);
    }
    for (e, text) in [(&first, "90 min"), (&other, "1 h 30 min")] {
        let answer = e.answer("1:30 h in min", &r);
        assert_eq!(answer.answers[0].text, text);
        assert_eq!(answer.menus[0].options.len(), 2);
    }
}

#[test]
fn place_names_can_coincide_with_calendar_and_clock_words() {
    let mut r = request("en");
    let e = engine(&["pl", "en"], "en");
    assert_eq!(
        e.answer("5 pm pt et", &r).answers[0].text,
        "December 29, 2026, 8:00 pm Eastern",
    );
    r.zone = "Europe/Luxembourg".into();
    r.now = "2026-12-30T18:00:00Z".parse().unwrap();
    let e = engine(&["en", "ko"], "en");
    assert_eq!(
        e.answer("오후 3시 반 뉴욕", &r).parsed.unwrap().text,
        "December 30, 2026, 3:30 pm New York",
    );
    let e = engine(&["en", "ro"], "en");
    assert_eq!(
        e.answer("cât e ceasul la Tokyo", &r).parsed.unwrap().text,
        "now at time zone Tokyo",
    );
    assert_eq!(
        e.answer("mâine la 15:00", &r).answers[0].text,
        "December 31, 2026, 3:00 pm Luxembourg",
    );
}

#[test]
fn a_zone_suffix_wins_over_a_place_with_the_same_name() {
    let mut r = request("en");
    r.zone = "Europe/Luxembourg".into();
    r.now = "2026-12-30T18:00:00Z".parse().unwrap();
    for active in [["en", "is"], ["is", "en"]] {
        let e = engine(&active, "en");
        let answer = e.answer("15:00 að íslenskum tíma", &r);
        assert_eq!(
            answer.answers[0].text,
            "December 30, 2026, 4:00 pm Luxembourg"
        );
    }
}

#[test]
fn a_city_on_zero_offset_in_winter_cannot_introduce_an_offset() {
    let r = request("en");
    for active in [["en", "hu"], ["hu", "en"]] {
        let e = engine(&active, "en");
        let answer = e.answer("3pm London-5h", &r);
        assert_eq!(
            answer.parsed.unwrap().text,
            "December 30, 2026, 3:00 pm London, United Kingdom − 5 hours"
        );
        assert_eq!(answer.answers[0].text, "December 30, 2026, 2:00 am Pacific");
    }
    let e = engine(&["en"], "en");
    for zone in ["UTC", "GMT"] {
        let answer = e.answer(&format!("3pm {zone}-5"), &r);
        assert!(answer.parsed.unwrap().text.ends_with("UTC-05:00"), "{zone}");
    }
}

#[test]
fn a_duration_after_an_operator_is_not_part_of_the_preceding_date() {
    let e = engine(&["en"], "en");
    let answer = e.answer("a week from tomorrow + 25:00 - 1 h", &request("en"));
    assert_eq!(answer.answers[0].text, "January 5, 2027, 11:25 pm Pacific");
}

#[test]
fn timestamp_markers_never_enter_the_reading_menu() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let answer = e.answer("2027-01-01T00:00:00Z in unix", &r);
    assert_eq!(answer.answers[0].text, "1798761600");
    assert!(answer.menus.is_empty());
    let bad = e.answer("2026-12-30T25:00:00Z in Pacific", &r);
    let error = bad.error.unwrap();
    assert_eq!(error.reason, unitcast::Reason::InvalidNumber);
    assert_eq!((error.span.start, error.span.end), (0, 20));
}

#[test]
fn a_spoken_date_can_anchor_a_relative_duration() {
    let e = engine(&["de"], "en");
    let mut r = request("de");
    r.now = "2027-01-01T12:00:00Z".parse().unwrap();
    for (q, result) in [
        ("heute in 90 Tagen", "Thursday, April 1, 2027"),
        ("morgen in 90 Tagen", "Friday, April 2, 2027"),
    ] {
        let answer = e.answer(q, &r);
        assert!(
            answer.answers.iter().any(|a| a.text == result),
            "{q} gave {:?} {:?}",
            answer.parsed,
            answer.error
        );
    }
    let today = e.answer("heute in 90 Tagen", &r);
    let implied = e.answer("in 90 Tagen", &r);
    assert_eq!(today.parsed.unwrap().text, implied.parsed.unwrap().text);
}

#[test]
fn the_supplied_instant_discards_only_the_fraction_of_a_second() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2027-01-01T12:34:56.789Z".parse().unwrap();
    assert_eq!(
        e.answer("now in unix", &r).answers[0].text,
        r.now.as_second().to_string()
    );
    let relative = e.answer("in 2 hours", &r);
    assert!(relative.parsed.unwrap().text == "now + 2 hours");
    assert!(
        relative
            .answers
            .iter()
            .any(|a| a.text.contains("6:34:56 am"))
    );
}

#[test]
fn unit_after_an_interval_with_minutes_selects_the_result_unit() {
    let e = engine(&["en"], "en");
    let r = request("en");
    assert_eq!(e.answer("9 to 17:30", &r).buttons.unwrap().len(), 10);
    for (q, result) in [
        ("9 to 17:30 h", "8.5 h"),
        ("9:00 to 17:30 min", "510 min"),
        ("from 9 to 17:30 min", "510 min"),
        ("9-17:30 min", "510 min"),
    ] {
        let answer = e.answer(q, &r);
        assert_eq!(
            answer.answers.first().map(|a| a.text.as_str()),
            Some(result),
            "{q} {:?}",
            answer.error
        );
    }
    assert!(e.answer("from 9 to 17 min", &r).error.is_some());
}

#[test]
fn surrounding_words_choose_the_language_for_ambiguous_places() {
    let e = engine(&["de", "en"], "en");
    let r = request("en");
    let answer = e.answer("now in Kathmandu", &r);
    assert!(
        answer.answers[0].text.ends_with(" Kathmandu"),
        "{:?}",
        answer.answers[0]
    );
}

#[test]
fn bundled_zone_rules_preserve_the_instant_after_offset_changes() {
    use unitcast::Way;
    for (language, text, local, utc) in [
        (
            "en",
            "Mar 1, 2027 at 9 am in Vancouver",
            "2027-03-01T10:00:00-07:00",
            "2027-03-01T17:00:00Z",
        ),
        (
            "pa",
            "ਵੈਨਕੂਵਰ ਵਿੱਚ ਕੀ ਟਾਈਮ ਹੈ",
            "2026-12-30T11:00:00-07:00",
            "2026-12-30T18:00:00Z",
        ),
        (
            "gl",
            "que hora é na Habana",
            "2026-12-30T14:00:00-04:00",
            "2026-12-30T18:00:00Z",
        ),
    ] {
        let mut r = request(language);
        r.now = "2026-12-30T18:00:00Z".parse().unwrap();
        let answer = engine(&[language], "en").answer(text, &r);
        if language == "pa" {
            let source = answer.parsed.as_ref().unwrap().segments[0].source;
            assert_eq!((source.start, source.end), (0, text.encode_utf16().count()));
        }
        let copy = |way| {
            answer.answers[0]
                .copies
                .iter()
                .find(|a| a.way == way)
                .unwrap()
                .text
                .as_str()
        };
        assert_eq!(copy(Way::Iso), local, "{text}");
        assert_eq!(copy(Way::IsoUtc), utc, "{text}");
    }
}

#[test]
fn explicit_half_day_marks_are_not_unit_fallbacks() {
    let e = engine(&["en"], "en");
    for text in [
        "0 pm",
        "20 am / 360",
        "3 pm m",
        "3 pm in",
        "3 kg at 2 pm",
        "2 in / 4 pm",
        "5 pm / am",
        "10 pm per 5 s",
    ] {
        let answer = e.answer(text, &request("en"));
        assert!(answer.error.is_some(), "{text}: {:?}", answer.parsed);
    }
}

#[test]
fn elapsed_time_can_supply_a_missing_amount() {
    let e = engine(&["en"], "en");
    for (q, expected) in [
        ("12:30 for 90 min", "8.333333333"),
        ("8:45 x 7", "61.25 h"),
        ("7 x 8:45", "61.25 h"),
        ("200 barrels at 12:30", "2,500 h"),
        ("3:00 2", "3.03 h"),
        ("23:59:59 h 0:00:01", "24 h"),
    ] {
        let answer = e.answer(q, &request("en"));
        assert_eq!(
            answer.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{q}: {:?} {:?}",
            answer.parsed,
            answer.error
        );
    }
}

#[test]
fn a_hyphenated_zone_suffix_cannot_turn_into_a_subtraction() {
    let e = engine(&["af"], "en");
    let r = request("af");
    let source = e.answer("15:00 Tokio-tyd", &r);
    assert!(source.parsed.unwrap().text.ends_with("Tokyo"));
    assert!(e.answer("(15:00 Tokio-tyd) / 3", &r).error.is_some());
}

#[test]
fn a_capitalized_zone_after_a_clock_takes_precedence_over_weekday_initials() {
    for active in [["en", "ca"], ["ca", "en"]] {
        let e = engine(&active, "en");
        let reply = e.answer("3 pm DC", &request("en"));
        assert!(reply.parsed.unwrap().text.ends_with("Washington D.C."));
    }
}

#[test]
fn a_number_without_an_epoch_cannot_be_converted_to_a_known_zone() {
    for active in [["es", "en"], ["en", "es"]] {
        let result = engine(&active, "en").answer("1700000000 in UTC", &request(active[0]));
        let error = result.error.unwrap();
        assert_eq!(error.reason, unitcast::Reason::IncompatibleUnits);
        assert_eq!((error.span.start, error.span.end), (0, 17));
    }
}

#[test]
fn range_markers_can_also_be_places_and_weekday_abbreviations() {
    let e = engine(&["en", "af"], "en");
    assert_eq!(
        e.answer("van 9:00 tot 17:30", &request("en")).answers[0].text,
        "8.5 h"
    );
    for active in [["en", "fi"], ["fi", "en"]] {
        let e = engine(&active, "en");
        assert_eq!(
            e.answer("9 am to", &request("en")).error.unwrap().reason,
            unitcast::Reason::Incomplete
        );
    }
}

#[test]
fn a_clock_prefix_can_also_spell_a_place() {
    let mut r = request("en");
    r.zone = "Europe/Luxembourg".into();
    r.now = "2026-12-30T18:00:00Z".parse().unwrap();
    for (code, text, control) in [
        ("sv", "kl 15:00 i Tokyo", "15:00 in Tokyo"),
        ("ur", "شام 5 بجے ٹوکیو", "5 pm Tokyo"),
    ] {
        let e = engine(&["en", code], "en");
        assert_eq!(
            e.answer(text, &r).parsed.unwrap().text,
            e.answer(control, &r).parsed.unwrap().text,
            "{text}"
        );
    }
}

#[test]
fn a_relative_phrase_uses_the_written_day_and_time() {
    let r = request("en");
    let e = engine(&["af", "en"], "en");
    assert_eq!(
        e.answer("in a week", &r).answers[0].text,
        "Tuesday, January 5, 2027"
    );
    let e = engine(&["et", "en"], "en");
    assert_eq!(
        e.answer("kolme päeva pärast homme kell 15:00", &r)
            .parsed
            .unwrap()
            .text,
        e.answer("3 days after tomorrow 15:00", &r)
            .parsed
            .unwrap()
            .text
    );
}

#[test]
fn a_duration_target_can_be_marked_by_the_unit_itself_inside_parentheses() {
    let r = request("en");
    let e = engine(&["tr"], "en");
    for source in [
        "1:30 kaç dakika",
        "19:30 kaç saat kaldı",
        "09:00-17:00 kaç saat var",
    ] {
        let direct = e.answer(source, &r).parsed.unwrap().text;
        let nested = e.answer(&format!("({source}) / 2"), &r);
        assert!(nested.parsed.unwrap().text.contains(&direct), "{source}");
    }
}

#[test]
fn a_wait_needs_a_time_of_day_but_a_duration_can_exceed_twenty_four_hours() {
    let r = request("en");
    for (code, text, duration) in [
        ("az", "39328:30-a neçə saat qalıb", "39328:30 saat"),
        ("uz", "39328:30 ga necha soat qoldi", "39328:30 soat"),
    ] {
        let e = engine(&[code], "en");
        let error = e.answer(text, &r).error.unwrap();
        assert_eq!(error.reason, unitcast::Reason::IncompatibleUnits, "{text}");
        assert_eq!(error.span.text(text), Some(text));
        assert_eq!(
            e.answer(duration, &r).parsed.unwrap().text,
            "39,328.5 hours",
            "{duration}"
        );
    }
}

#[test]
fn a_long_duration_can_still_answer_a_question_about_its_size() {
    for (language, text, value) in [
        ("az", "14336:30 neçə saat qalıb", "14,336"),
        ("tr", "4416:30 kaç saat kaldı", "4416"),
        ("tr", "38350:30'a kaç saat kaldı", "38,350"),
    ] {
        let e = engine(&[language], "en");
        let parsed = e.answer(text, &request("en")).parsed.unwrap();
        assert_eq!(
            parsed.text,
            format!("{value} minutes + 30 seconds → hours"),
            "{text}"
        );
    }
}

#[test]
fn an_impossible_calendar_date_is_not_a_weekday_with_a_missing_operator() {
    let query = "Mar 32, 2027 at 1 am + 1 h";
    let error = engine(&["en", "es"], "en")
        .answer(query, &request("en"))
        .error
        .unwrap();
    assert_eq!(error.reason, unitcast::Reason::InvalidNumber);
    assert_eq!(error.span.text(query), Some("Mar 32, 2027"));
}

#[test]
fn dividing_a_group_does_not_turn_a_date_into_a_different_interval() {
    for (code, phrase) in [
        ("ko", "1월 1일부터 3일 후"),
        ("kn", "ಜನವರಿ 1 ರಿಂದ 3 ದಿನಗಳ ನಂತರ"),
        ("ml", "ജനുവരി 1 മുതൽ 3 ദിവസം കഴിഞ്ഞ്"),
        ("ka", "3 დღეში"),
    ] {
        let r = request(code);
        let e = engine(&[code], "en");
        let date = e.answer(phrase, &r).parsed.unwrap().text;
        assert!(date.ends_with(" + 3 days"), "{date}");
        let grouped = format!("({phrase}) / 2");
        let reply = e.answer(&grouped, &r);
        assert!(reply.error.is_some(), "{grouped} {:?}", reply.parsed);
    }
}

#[test]
fn words_not_shared_with_timestamps_cannot_introduce_an_offset() {
    let e = engine(&["fi"], "en");
    let r = request("fi");
    let parsed = e
        .answer("ensi maanantaina 9:00-17:30", &r)
        .parsed
        .unwrap()
        .text;
    assert!(parsed.contains(" − "), "{parsed}");
}

#[test]
fn explicit_endings_cannot_be_dropped_to_form_a_product_or_rate() {
    for (code, text) in [
        ("az", "74661 + 9-dan 17-yə qədər"),
        ("kk", "40971:30-ға дейін неше минут қалды"),
    ] {
        let reply = engine(&[code], code).answer(text, &request(code));
        assert_eq!(
            reply.error.unwrap().reason,
            unitcast::Reason::IncompatibleUnits,
            "{text}"
        );
    }
}

#[test]
fn an_oversized_hour_cannot_open_a_clock_or_range() {
    for (language, text) in [
        ("es", "de 33406 a 17 h"),
        ("fr", "de 85418h à 17h"),
        ("lt", "nuo 21006 iki 17"),
        ("bg", "в 33676:30 ч"),
        ("ru", "с 23474 до 17 ч"),
        ("bn", "96122 থেকে 17 পর্যন্ত"),
        ("pa", "4453 ਤੋਂ ਸ਼ਾਮ 5 ਵਜੇ ਤੱਕ"),
        ("hi", "52583 से शाम 5 बजे तक"),
    ] {
        let result = engine(&[language], language).answer(text, &request(language));
        let error = result.error.unwrap();
        assert!(
            error.span.text(text).is_some_and(|s| !s.is_empty()),
            "{text}"
        );
    }
}

#[test]
fn clock_and_calendar_segments_do_not_absorb_connectors() {
    for (code, text, expected) in [
        ("de", "15 Uhr in Seattle wie spät in London", "15 Uhr"),
        (
            "en",
            "3 pm Sri Lanka now in St. Petersburg, FL",
            "3 pm Sri Lanka",
        ),
        ("lt", "2026 m. sausio 15 d.", "2026 m. sausio 15"),
    ] {
        let e = engine(&[code], "en");
        let parsed = e.answer(text, &request(code)).parsed.unwrap();
        assert_eq!(
            parsed.segments[0].source.text(text),
            Some(expected),
            "{text}"
        );
    }
}

#[test]
fn relative_markers_supply_both_the_anchor_and_an_unwritten_count() {
    for (code, text, anchor, unit) in [
        ("ar", "بعد ساعة", "بعد", "ساعة"),
        ("et", "nädala pärast", "pärast", "nädala"),
        ("fi", "tunnin päästä", "päästä", "tunnin"),
    ] {
        let e = engine(&[code], "en");
        let parsed = e.answer(text, &request(code)).parsed.unwrap();
        let sources: Vec<_> = parsed
            .segments
            .iter()
            .filter_map(|s| s.source.text(text))
            .collect();
        assert_eq!(sources, [anchor, anchor, unit], "{text}");
    }
}

#[test]
fn connected_clock_questions_keep_both_destinations() {
    let r = request("ca");
    let e = engine(&["ca"], "en");
    let text = "quina hora és a Nova York quina hora és a Tòquio";
    let result = e.answer(text, &r);
    assert!(
        result
            .parsed
            .unwrap()
            .text
            .ends_with("at time zone New York at time zone Tokyo"),
        "{text}"
    );
}

#[test]
fn clocks_with_a_postposed_question_can_name_a_second_destination() {
    for (code, first, second) in [
        ("kk", "Нью-Йоркте сағат қанша", "Лондонда қазір сағат неше"),
        ("hi", "मैसूर में समय", "टोक्यो में समय"),
        ("am", "ለንደን ውስጥ ስንት ሰዓት ነው", "አሁን ኒው ዮርክ ስንት ሰዓት ነው"),
    ] {
        let r = request(code);
        let e = engine(&[code], "en");
        let source = format!("{first} {second}");
        let joined = e.answer(&source, &r);
        let parsed = joined.parsed.unwrap();
        assert_eq!(parsed.text.matches("at time zone").count(), 2, "{source}");
        assert_eq!(parsed.segments[0].source.text(&source), Some(first));
        assert_eq!(
            joined.answers[0].text,
            e.answer(second, &r).answers[0].text,
            "{source}"
        );
    }
}

#[test]
fn a_year_month_and_day_do_not_become_three_durations_in_a_product() {
    let e = engine(&["zh"], "en");
    let r = request("zh");
    let text = "(2026年1月15日) / 27431";
    let problem = e.answer(text, &r).error.unwrap();
    assert_eq!(problem.reason, unitcast::Reason::IncompatibleUnits);
    assert_eq!(problem.span.text(text), Some(text));
}

#[test]
fn a_named_half_hour_completes_an_interval_endpoint() {
    let e = engine(&["nl"], "en");
    let text = "van 1 januari tot 15 maart half drie";
    let reply = e.answer(text, &request("en"));
    assert_eq!(
        reply.parsed.unwrap().text,
        "March 15, 2027, 2:30 am Pacific − January 1, 2027, 12:00 am Pacific"
    );
}

#[test]
fn an_explicit_clock_can_anchor_a_relative_duration() {
    let e = engine(&["et"], "en");
    let text = "3 päeva pärast 15:00 Tokyo aja järgi";
    let result = e.answer(text, &request("en"));
    let parsed = result.parsed.unwrap().text;
    assert!(parsed.ends_with("3:00 pm Tokyo + 3 days"), "{parsed}");
    let e = engine(&["th"], "en");
    let text = "3 วันก่อน 9 โมงเช้าเวลานิวยอร์ก";
    let result = e.answer(text, &request("en"));
    let parsed = result.parsed.unwrap().text;
    assert!(parsed.ends_with("9:00 am New York − 3 days"), "{parsed}");
}

#[test]
fn grouped_ranges_keep_their_complete_opening_phrase() {
    let e = engine(&["fil"], "en");
    let settings = request("fil");
    for (query, expected) in [
        (
            "mula Enero 1 hanggang Marso 15",
            "March 15, 2027 − January 1, 2027",
        ),
        (
            "ilang araw mula Enero 1 hanggang Marso 15",
            "March 15, 2027 − January 1, 2027 → days",
        ),
    ] {
        let plain = e.answer(query, &settings);
        assert_eq!(plain.parsed.unwrap().text, expected);
        let half = e.answer(&format!("({query}) / 2"), &settings);
        assert_eq!(half.parsed.unwrap().text, format!("({expected}) ÷ 2"));
    }
}

#[test]
fn an_explicit_clock_prefix_is_not_split_to_make_a_quotient() {
    for (code, text) in [
        ("es", "(mañana a las 15) / 20100"),
        ("sq", "(nesër në orën 15:00) / 59830"),
    ] {
        let reply = engine(&[code], code).answer(text, &request(code));
        assert_eq!(
            reply.error.unwrap().reason,
            unitcast::Reason::IncompatibleUnits,
            "{text}"
        );
    }
}

#[test]
fn impossible_hours_cannot_open_a_clock_interval() {
    for (language, query) in [
        ("az", "31599:00-dan 17:30-a qədər"),
        ("et", "12437:00-st 17:30-ni"),
    ] {
        let result = engine(&[language], "en").answer(query, &request(language));
        assert!(result.error.is_some(), "{query}: {:?}", result.parsed);
    }
}

#[test]
fn a_full_clock_or_date_at_the_end_of_a_range_can_take_a_target() {
    for (language, source, unit) in [
        ("eu", "9:00etatik 17:30era 2026/01/15", "egun"),
        ("fil", "mula 9 ng umaga hanggang 5 ng hapon", "oras"),
        ("id", "dari jam 9 sampai jam 17", "jam"),
        ("gu", "સવારે 9 થી સાંજે 5", "કલાક"),
    ] {
        let e = engine(&[language], "en");
        let mut r = request(language);
        r.now = "2026-12-30T18:00:00Z".parse().unwrap();
        r.zone = "Europe/Luxembourg".into();
        let original = e.answer(source, &r).parsed.unwrap().text;
        let target = e.answer(&format!("{source} {unit}"), &r);
        let printed = target.parsed.map(|p| p.text);
        assert!(
            printed
                .as_ref()
                .is_some_and(|s| s.starts_with(&format!("{original} → "))),
            "{source} {unit}: {printed:?} {:?}",
            target.error
        );
    }
}

#[test]
fn a_day_of_month_followed_by_a_clock_is_not_a_leading_rate() {
    let e = engine(&["ja"], "en");
    let result = e.answer("2027年1月1日 23:00 UTC", &request("ja"));
    assert_eq!(result.parsed.unwrap().text, "January 1, 2027, 23:00 UTC");
}

#[test]
fn a_question_for_today_can_have_a_clock() {
    let r = request("en");
    for (code, query, source, time) in [
        (
            "ca",
            "quin dia és avui les 9 del matí a Londres",
            "quin dia és avui les 9 del matí",
            "December 29, 2026, 5:00 pm London, United Kingdom",
        ),
        (
            "is",
            "hvaða dagur er í dag klukkan hálf þrjú",
            "hvaða dagur er í dag klukkan hálf þrjú",
            "December 29, 2026, 2:30 am Pacific",
        ),
        (
            "it",
            "che giorno è oggi le 5 del pomeriggio a Madrid",
            "che giorno è oggi le 5 del pomeriggio",
            "December 30, 2026, 2:00 am Madrid",
        ),
    ] {
        let e = engine(&[code], "en");
        let a = e.answer(query, &r);
        assert_eq!(a.answers[0].text, time, "{query}: {:?}", a.error);
        assert_eq!(
            a.parsed.unwrap().segments[0].source.text(query),
            Some(source)
        );
    }
}

#[test]
fn a_question_for_the_day_has_the_answers_of_its_date() {
    for (code, query, day) in [
        (
            "en",
            "what day of the week is July 4 2027",
            "Sunday, July 4, 2027",
        ),
        (
            "de",
            "welcher Wochentag ist der 4. Juli 2027",
            "Sonntag, 4. Juli 2027",
        ),
        (
            "es",
            "qué día de la semana es el 4 de julio de 2027",
            "domingo, 4 de julio de 2027",
        ),
        ("ar", "أي يوم يوافق 4 يوليو 2027", "الأحد، 4 يوليو 2027"),
        ("ko", "2027년 7월 4일 무슨 요일", "2027년 7월 4일 일요일"),
        ("ja", "2027年7月4日は何曜日", "2027年7月4日日曜日"),
    ] {
        let e = engine(&[code], code);
        let r = request(code);
        let result = e.answer(query, &r);
        assert_eq!(result.answers[0].kind, unitcast::Kind::Date);
        assert_eq!(result.answers[0].text, day);
        for date in [day, "2027-07-04"] {
            let plain = e.answer(date, &r);
            assert_eq!(
                plain.parsed.map(|p| p.text),
                result.parsed.as_ref().map(|p| p.text.clone())
            );
            assert_eq!(plain.answers, result.answers, "{query}");
        }
    }
    let e = engine(&["en"], "en");
    let r = request("en");
    assert_eq!(
        e.answer("july 4, 2027 day of the week", &r)
            .parsed
            .unwrap()
            .text,
        "July 4, 2027"
    );
    for invalid in ["Monday, July 4, 2027", "July 4, 2027 Monday"] {
        assert_eq!(
            e.answer(invalid, &r).error.unwrap().reason,
            unitcast::Reason::InvalidNumber,
            "{invalid}"
        );
    }
}

#[test]
fn zone_difference_compares_both_places_at_noon_on_the_same_day() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    for (now, hours) in [
        ("2027-01-15T20:00:00Z", "17 h"),
        ("2027-07-15T20:00:00Z", "16 h"),
    ] {
        r.now = now.parse().unwrap();
        for q in [
            "time difference between Tokyo and Los Angeles",
            "time difference between Los Angeles and Tokyo",
        ] {
            let answer = e.answer(q, &r);
            assert_eq!(
                answer.answers.first().map(|a| a.text.as_str()),
                Some(hours),
                "{q}: {:?} {:?}",
                answer.parsed,
                answer.error
            );
        }
    }
}

#[test]
fn today_in_a_place_is_the_date_there() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (query, day) in [
        ("what day is today", "Tuesday, December 29, 2026"),
        ("what day is it", "Tuesday, December 29, 2026"),
        ("what day is it in Tokyo", "Wednesday, December 30, 2026"),
        (
            "what day is it right now in Tokyo",
            "Wednesday, December 30, 2026",
        ),
        (
            "what day is tomorrow in Tokyo",
            "Thursday, December 31, 2026",
        ),
    ] {
        let a = e.answer(query, &r);
        assert_eq!(a.answers[0].text, day, "{query}: {:?}", a.error);
    }
    for text in [
        "Tokyo local time today",
        "what time is it today in Tokyo",
        "time in Tokyo today",
    ] {
        assert_eq!(
            e.answer(text, &r).answers[0].text,
            "December 30, 2026, 2:36 pm Tokyo"
        );
    }
}

#[test]
fn today_has_a_separate_answer_for_each_city_with_the_same_name() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let days = [
        "Wednesday, December 30, 2026 (Birmingham, United Kingdom)",
        "Tuesday, December 29, 2026 (Birmingham, Alabama)",
    ];
    for text in [
        "today in Birmingham",
        "what day is it in Birmingham",
        "Birmingham today",
    ] {
        let response = e.answer(text, &r);
        let labels: Vec<_> = response.answers.iter().map(|a| a.label.as_str()).collect();
        assert_eq!(labels, days, "{text}");
    }
}

#[test]
fn a_divisor_after_a_grouped_countdown_applies_to_the_time_left() {
    let e = engine(&["az"], "en");
    let r = request("en");
    for inner in [
        "19:30-a neçə saat qalıb",
        "19:30-a qədər nece saat qalıb",
        "19:30 neçə saat qalıb",
    ] {
        let text = format!("({inner}) / 2");
        let a = e.answer(&text, &r);
        let bare = e.answer(inner, &r).parsed.unwrap();
        assert_eq!(a.parsed.unwrap().text, format!("({}) ÷ 2", bare.text));
        assert_eq!(a.answers[0].text, "10.95 h", "{text}");
    }
}

#[test]
fn a_countdown_cannot_lose_its_deadline_to_an_operator() {
    let e = engine(&["az"], "en");
    let r = request("en");
    let query = "19:30-a neçə dəqiqə qalıb";
    for arithmetic in ["/ 2", "+ 1 saat"] {
        let text = format!("{query} {arithmetic}");
        let answer = e.answer(&text, &r);
        assert!(answer.error.is_some(), "{text} {:?}", answer.parsed);
    }
}

#[test]
fn a_remaining_time_question_is_not_a_scalar_term() {
    let e = engine(&["az"], "az");
    let r = request("az");
    let text = "61812 + 19:30-a neçə saat qalıb";
    let error = e.answer(text, &r).error.unwrap();
    assert!(error.span.text(text).is_some_and(|s| !s.is_empty()));
    assert!(!e.answer("19:30-a neçə saat qalıb", &r).answers.is_empty());
}

#[test]
fn malformed_clocks_do_not_hide_known_places_or_endpoints() {
    for (code, text, clock) in [
        ("af", "van 34047:00 tot 17:30", "34047:00"),
        ("hy", "39857:00-ից մինչև 17:30", "39857:00"),
        ("ky", "Анкара убактысы менен 79155:00 Бишкекте", "79155:00"),
        ("hu", "45328:00 New York-i idő szerint", "45328:00"),
        ("sv", "på lördag kl 69021:00", "69021:00"),
    ] {
        let e = engine(&[code], code);
        let r = request(code);
        let error = e.answer(text, &r).error.unwrap();
        assert_eq!(error.reason, unitcast::Reason::InvalidNumber);
        assert!(error.span.text(text).unwrap().contains(clock));
        let fixed = text.replace(clock, "9:00");
        assert!(!e.answer(&fixed, &r).answers.is_empty(), "{fixed}");
    }
}

#[test]
fn colon_fields_are_two_tight_digits_with_optional_fractional_seconds() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for text in [
        "1:0",
        "1:005",
        "1:100",
        "1: 20",
        "1 :20",
        "1:0.5",
        "1:3e2",
        "1:23:4",
        "1:23:004",
        "1:23:45.1234567890",
        "1:20:",
        "1:",
    ] {
        let error = e.answer(text, &r).error.unwrap();
        assert_eq!(error.reason, unitcast::Reason::Syntax, "{text}");
        assert_eq!(error.span.start, text.rfind(':').unwrap(), "{text}");
        assert_eq!(error.span.text(text), Some(":"), "{text}");
    }
    assert!(e.answer("1:23:45.123456789", &r).error.is_none());
    let text = "mañana a las 15:00 100 pesos en dólares";
    let e = engine(&["es"], "es");
    let error = e.answer(text, &request("es")).error.unwrap();
    assert_eq!(error.reason, unitcast::Reason::Syntax);
    assert_eq!(error.span.text(text), Some(":"));
}

#[test]
fn an_invalid_date_keeps_the_clock_and_stops_at_the_closing_parenthesis() {
    for (code, text, marked) in [
        ("en", "(15/01/2026) / 26968", "15/01/2026"),
        (
            "en",
            "Friday, Jan 15, 2026 18:00",
            "Friday, Jan 15, 2026 18:00",
        ),
        (
            "hy",
            "2026 թ. հունվարի 15 ուրբաթ օրը ժամը 18:00",
            "2026 թ. հունվարի 15 ուրբաթ օրը",
        ),
    ] {
        let problem = engine(&[code], "en")
            .answer(text, &request("en"))
            .error
            .unwrap();
        assert_eq!(problem.reason, unitcast::Reason::InvalidNumber, "{text}");
        assert_eq!(problem.span.text(text), Some(marked), "{text}");
    }
}

#[test]
fn an_invalid_clock_marks_the_impossible_hour() {
    for (code, text, clock) in [
        ("bs", "sutra u 2803:00", "2803:00"),
        ("ca", "demà a les 31961:00", "31961:00"),
        ("hu", "pénteken 26306:00-kor", "26306:00"),
        ("bg", "утре в 71927:00", "71927:00"),
        ("mk", "утре во 91457:30 часот", "91457:30"),
        ("am", "23342:00 በቶኪዮ ሰዓት", "23342:00"),
        ("sq", "ora 63873:00 e Tiranës në Nju Jork", "63873:00"),
        ("he", "מחר בשעה 42326:00", "42326:00"),
        ("he", "ביום שישי ב-2347:00", "2347:00"),
    ] {
        let error = engine(&[code], code)
            .answer(text, &request(code))
            .error
            .unwrap();
        assert_eq!(error.reason, unitcast::Reason::InvalidNumber, "{text}");
        assert!(
            error.span.text(text).is_some_and(|s| s.contains(clock)),
            "{text}"
        );
    }
}

#[test]
fn a_prefix_cannot_consume_only_the_first_field_of_an_invalid_dotted_date() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, marked) in [
        ("$4322.0.9/GB * 10 GB", "4322.0.9"),
        ("$5.16.2026", "5.16.2026"),
    ] {
        let problem = e.answer(text, &r).error.unwrap();
        assert_eq!(problem.reason, unitcast::Reason::InvalidNumber, "{text}");
        assert_eq!(problem.span.text(text), Some(marked), "{text}");
    }
    assert_eq!(
        e.answer("$2026.5.23", &r).error.unwrap().reason,
        unitcast::Reason::Syntax
    );
}

#[test]
fn tomorrow_is_local_even_on_the_night_the_clocks_change() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2027-03-28T00:30:00Z".parse().unwrap();
    let result = e.answer("tomorrow in Birmingham", &r);
    let days: Vec<_> = result.answers.iter().map(|a| a.label.as_str()).collect();
    assert_eq!(
        days,
        [
            "Monday, March 29, 2027 (Birmingham, United Kingdom)",
            "Sunday, March 28, 2027 (Birmingham, Alabama)",
        ]
    );
}

#[test]
fn a_zone_conversion_outside_the_timestamp_range_reports_an_error() {
    let e = engine(&["en"], "en");
    let r = request("en");
    // The last whole second Jiff can represent is 9999-12-30T22:00:00Z.
    let last = e.answer("dec 30 9999 2 pm in tokyo", &r);
    assert!(
        last.answers[0]
            .copies
            .iter()
            .any(|c| c.text == "9999-12-30T22:00:00Z")
    );
    for query in [
        "dec 30 9999 2:00:01 pm in tokyo",
        "dec 31 9999 11 pm in tokyo",
    ] {
        let answer = e.answer(query, &r);
        assert!(answer.answers.is_empty(), "{query}");
        assert_eq!(
            answer.error.unwrap().reason,
            unitcast::Reason::OutOfDomain,
            "{query}"
        );
    }
}

#[test]
fn the_word_for_the_date_works_like_the_word_for_the_time() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let texts = |q: &str| {
        let a = e.answer(q, &r);
        let line = a.parsed.unwrap_or_else(|| panic!("{q}: {:?}", a.error));
        (line.text, a.answers[0].text.clone())
    };
    for query in [
        "{} in Tokyo",
        "{} Tokyo",
        "Tokyo {}",
        "the {} in Tokyo",
        "current {} in Tokyo",
        "what is the {} in Tokyo",
    ] {
        let (line, time) = texts(&query.replace("{}", "time"));
        assert!(line == "now at time zone Tokyo", "{query}: {line}");
        assert_eq!(time, "December 30, 2026, 2:36 pm Tokyo");
        for word in ["date", "day"] {
            let (line, date) = texts(&query.replace("{}", word));
            assert_eq!(line, "now at time zone Tokyo → date", "{query}");
            assert_eq!(date, "Wednesday, December 30, 2026", "{query}");
        }
    }
    for (query, line) in [
        ("5 days", "5 days"),
        ("5 day", "5 days"),
        ("day in hours", "1 day → hours"),
        ("day in 48 hours", "48 hours → days"),
        ("day in 1 week", "1 week → days"),
        ("the day in 48 hours", "48 hours → days"),
        ("48 hours in the day", "48 hours → days"),
        ("100 USD per day", "100 USD/day"),
    ] {
        assert_eq!(texts(query).0, line);
    }
    // A question about the day adds nothing to a time that the query names itself.
    for (question, moment) in [
        ("what day is it in 3 hours", "in 3 hours"),
        ("what day is it in 3 days", "in 3 days"),
        ("what day is it 3 hours from now", "3 hours from now"),
        ("what date is it 2 weeks ago", "2 weeks ago"),
        ("what day is it tomorrow", "tomorrow"),
        ("day until 6pm", "days until 6pm"),
        ("day until midnight", "days until midnight"),
        ("date in UTC unix", "date in UTC to unix"),
    ] {
        assert_eq!(texts(question), texts(moment), "{question}");
    }
    for (code, expected, questions) in [
        (
            "de",
            "Mittwoch, 30. Dezember 2026",
            [
                "morgen",
                "welcher Tag ist morgen",
                "welcher Wochentag ist morgen",
            ],
        ),
        (
            "es",
            "miércoles, 30 de diciembre de 2026",
            [
                "mañana",
                "qué día es mañana",
                "qué día de la semana es mañana",
            ],
        ),
        (
            "ar",
            "الأربعاء، 30 ديسمبر 2026",
            ["غدا", "أي يوم غدا", "أي يوم هو غدا"],
        ),
        (
            "ko",
            "2026년 12월 30일 수요일",
            ["내일", "내일 무슨 요일", "내일은 무슨 요일"],
        ),
        (
            "ja",
            "2026年12月30日水曜日",
            ["明日", "明日の日付", "明日の日付は何月何日"],
        ),
    ] {
        let reader = engine(&[code], code);
        for question in questions {
            let answers = reader.answer(question, &request(code)).answers;
            assert_eq!(answers[0].text, expected, "{question}");
        }
    }
}

#[test]
fn a_bare_hour_can_open_a_question_with_two_places() {
    for line in include_str!("fixtures/bare_hours.txt").lines() {
        let [code, later, one] = line.split(" | ").collect::<Vec<_>>().try_into().unwrap();
        for (query, hour, day) in [(later, 15, 30), (one, 1, 29)] {
            let answer = engine(&[code], "en").answer(query, &request(code));
            // London is nine hours behind Tokyo.
            let copy = format!("2026-12-{day}T{:02}:00", (hour + 15) % 24);
            assert!(
                answer.answers.first().is_some_and(|a| {
                    a.text.contains("London") && a.copies.iter().any(|c| c.text.starts_with(&copy))
                }),
                "{query} {:?} {:?}",
                answer.parsed,
                answer.error
            );
        }
    }
}

/// Capitals favor the place and lowercase letters favor the article. Past
/// use overrides the letter case, and the menu offers both readings.
#[test]
fn an_article_before_an_hour_can_have_the_name_of_a_place() {
    let place = |e: &Engine, r: &Request, query: &str| {
        let answer = e.answer(query, r);
        assert!(answer.menus.iter().any(|m| m.options.len() == 2), "{query}");
        answer.parsed.unwrap().text.contains("Los Angeles")
    };
    for (code, article) in [
        (
            "ca",
            ["la 1:30", "la 1 de la tarda", "de la 1:30 a les 3:00"],
        ),
        (
            "es",
            ["la 1:30", "la 1 de la tarde", "de la 1:30 a las 3:00"],
        ),
    ] {
        let e = engine(&[code], "en");
        let mut r = request("en");
        for query in article {
            assert!(!place(&e, &r, query), "{query}");
        }
        assert!(place(&e, &r, "LA 15:00"));
        let used = format!("9\t{}\t@Los Angeles", r.now.as_millisecond());
        r.favourites = Scores::decode(&used);
        assert!(place(&e, &r, "la 1:30"));
    }
}

/// A word that marks an hour can also connect two dates.
#[test]
fn a_complete_date_after_a_range_word_is_no_hour() {
    for (code, query) in [
        ("el", "5 Ιανουαρίου έως 10 Φεβρουαρίου"),
        ("es", "5 de enero a las 10/02/2027"),
        ("gl", "5 de xaneiro a 10 de febreiro"),
        ("it", "dal 5 gennaio al 10 febbraio"),
        ("pt", "5 de janeiro a 10 de fevereiro"),
        ("pt", "5 de janeiro as 10 de fevereiro"),
        ("rm", "5 da schaner a la 10 da favrer"),
    ] {
        let answer = engine(&[code], "en").answer(query, &request(code));
        assert_eq!(answer.answers[0].text, "36 days", "{query}");
    }
}

/// A unit symbol can also be a country code.
#[test]
fn an_article_can_introduce_an_amount() {
    for (code, query, amount) in [
        ("it", "le 5 GB", true),
        ("es", "las 5 GB", true),
        ("el", "οι 5 GB", true),
        ("it", "alle 5 GB", false),
        ("id", "jam 5 GB", false),
    ] {
        let answer = engine(&[code], "en").answer(query, &request("en"));
        assert_eq!(answer.answers[0].text.contains("GiB"), amount, "{query}");
    }
}

/// With a moment the same words ask which day or what time it is, and with
/// a length of time how many units it has.
#[test]
fn a_question_for_a_number_can_also_ask_for_the_day_or_the_time() {
    for line in include_str!("fixtures/which_day.txt").lines() {
        let [code, query, expected] = line.split(" | ").collect::<Vec<_>>().try_into().unwrap();
        let answers = engine(&[code], "en").answer(query, &request("en")).answers;
        let first = answers.first().map(|a| a.text.replace('\u{202f}', " "));
        assert_eq!(first.as_deref().unwrap_or("-"), expected, "{query}");
    }
}

#[test]
fn every_word_for_today_works_alone_with_a_place_and_not_after_a_number() {
    let codes: Vec<_> = unitcast_catalog::language_codes().skip(1).collect();
    let errors = pool::map(codes, 24, |code| {
        let words = std::fs::read_to_string(format!("../data/language/{code}/words.txt")).unwrap();
        let phrases = words
            .lines()
            .find_map(|line| line.strip_prefix("today: "))
            .unwrap();
        let e = engine(&[code], "en");
        let r = request(code);
        let mut errors = vec![];
        for word in phrases.split(", ") {
            for (query, date) in [
                (word.to_owned(), "2026-12-29"),
                (format!("{word} Tokyo"), "2026-12-30"),
                (format!("Tokyo {word}"), "2026-12-30"),
            ] {
                let a = e.answer(&query, &r);
                let is_date = a
                    .answers
                    .first()
                    .is_some_and(|a| a.copies.iter().any(|c| c.text == date));
                if !is_date {
                    errors.push(format!("{code} {query}: {:?} {:?}", a.parsed, a.error));
                }
            }
            let query = format!("5 {word}");
            if let Some(a) = e.answer(&query, &r).answers.first()
                && matches!(
                    a.kind,
                    unitcast::Kind::LocalTime | unitcast::Kind::Date | unitcast::Kind::Time
                )
            {
                errors.push(format!("{code} {query}: {}", a.text));
            }
        }
        errors
    });
    let errors: Vec<_> = errors.into_iter().flatten().collect();
    assert!(errors.is_empty(), "{}\n{}", errors.len(), errors.join("\n"));
}

#[test]
fn zone_operations_compose_with_arithmetic_and_projections() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (query, line, expected) in [
        (
            "time in Seattle",
            "now at time zone Seattle",
            "December 29, 2026, 9:36 pm Seattle",
        ),
        (
            "date in Seattle",
            "now at time zone Seattle → date",
            "Tuesday, December 29, 2026",
        ),
        (
            "today in Tokyo",
            "now at time zone Tokyo → date",
            "Wednesday, December 30, 2026",
        ),
        (
            "3 pm in Tokyo time + 2 hours",
            "December 29, 2026, 3:00 pm Pacific at time zone Tokyo + 2 hours",
            "December 30, 2026, 10:00 am Tokyo",
        ),
        (
            "time until 3 pm in Tokyo time",
            "December 30, 2026, 3:00 pm Pacific at time zone Tokyo − now",
            "17.4 h",
        ),
        (
            "now in Tokyo - 30 min",
            "now at time zone Tokyo − 30 minutes",
            "December 30, 2026, 2:06 pm Tokyo",
        ),
        (
            "now in Tokyo to time",
            "now at time zone Tokyo → time",
            "2:36 pm",
        ),
        (
            "hours until jan 5",
            "January 5, 2027, 12:00 am Pacific − now → hours",
            "146.4 h",
        ),
        (
            "time until jan 5",
            "January 5, 2027, 12:00 am Pacific − now",
            "146.4 h",
        ),
    ] {
        let result = e.answer(query, &r);
        assert_eq!(result.parsed.unwrap().text, line, "{query}");
        assert_eq!(result.answers[0].text, expected, "{query}");
        assert_eq!(e.answer(line, &r).answers[0].text, expected, "{line}");
    }
    for (q, kind) in [
        ("jan 5 + 1 month + 1 week", Kind::Date),
        ("jan 5 + 1 hour", Kind::LocalTime),
        ("jan 5 + 3 pm", Kind::LocalTime),
        ("3 pm", Kind::Time),
        ("now to time", Kind::Time),
        ("now to date", Kind::Date),
    ] {
        assert_eq!(e.answer(q, &r).answers[0].kind, kind, "{q}");
    }
    for q in ["date in Birmingham", "now in Portland - 30 min"] {
        let answer = e.answer(q, &r);
        assert!(answer.answers.len() > 1 && answer.menus.is_empty(), "{q}");
    }
}

#[test]
fn every_language_reads_its_own_zone_and_projection_words() {
    use unitcast_parser::PrintedWords;
    let catalog = Catalog::load().unwrap();
    let mut failures = vec![];
    for code in language_codes() {
        let language = catalog.language(code).unwrap();
        let words = language.temporal();
        let e = engine(&[code], code);
        let r = request(code);
        for (target, expected) in [(words.date, Kind::Date), (words.time, Kind::Time)] {
            let q = format!("{} {} Tokyo → {target}", words.now, words.at_zone);
            let first = e.answer(&q, &r);
            let line = first
                .parsed
                .as_ref()
                .map(|p| p.text.as_str())
                .unwrap_or_default();
            let repeated = e.answer(line, &r);
            if first.answers.first().map(|a| a.kind) != Some(expected)
                || repeated.answers.first().map(|a| &a.text)
                    != first.answers.first().map(|a| &a.text)
            {
                failures.push(format!("{code} {q} gave {line} {:?}", first.error));
            }
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn composed_clock_endpoints_keep_their_calendar_and_source() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    for (query, equivalent) in [
        ("3 pm today to UTC", "today 3 pm to UTC"),
        ("today UTC+0 3 pm to UTC", "today UTC 3 pm to UTC"),
        ("Jan 5 UTC+0 3 pm to UTC", "Jan 5 UTC 3 pm to UTC"),
        ("3 pm in Tokyo-15:00 UTC", "3 pm in Tokyo - 15:00 UTC"),
        (
            "tomorrow in Tokyo 3 pm to UTC",
            "tomorrow in Tokyo at 3 pm to UTC",
        ),
        (
            "3 pm + (Jan 4 + 1 day) Tokyo to UTC",
            "3 pm + (Jan 5) Tokyo to UTC",
        ),
        (
            "(3 pm to time) Jan 5 Tokyo to UTC",
            "3 pm Jan 5 Tokyo to UTC",
        ),
        ("1 to 5 pm Pacific", "1 pm to 5 pm Pacific"),
        ("5 pm Pacific to 8", "5 pm Pacific to 8 pm"),
        ("1 to (5 pm to time)", "1 pm to 5 pm"),
        ("(5 pm to time) to 8", "5 pm to 8 pm"),
        ("(17:00 to time) to 8", "17:00 to 8"),
        ("1 to (now in Tokyo to time)", "1 pm to 2:36 pm"),
        ("1 to (now to time) Pacific", "1 pm to 9:36 pm Pacific"),
        ("from now to (10 pm to time)", "from now to 10 pm"),
        ("from now to midnight", "time until midnight"),
        ("from tomorrow to 3 pm", "from tomorrow at midnight to 3 pm"),
        (
            "from (tomorrow in Tokyo) to 3 pm Tokyo",
            "from (tomorrow in Tokyo at midnight) to 3 pm Tokyo",
        ),
        ("from 9 pm to (3 am + 1 hour)", "from 9 pm to 4 am"),
        ("from 9 pm Pacific to 3 am Pacific", "from 9 pm to 3 am"),
        ("from now in Pacific to midnight", "time until midnight"),
        ("from now + 0 hours to midnight", "time until midnight"),
        (
            "from now in Tokyo to midnight Tokyo",
            "time until midnight Tokyo",
        ),
        (
            "Jan 5 + (today in Tokyo - today in UTC) to UTC",
            "Jan 5 to UTC",
        ),
        (
            "Jan 5 + (today in UTC - today in Tokyo) to UTC",
            "Jan 5 to UTC",
        ),
        ("9 pm to (3 am to time)", "9 pm to 3 am"),
        ("9 am - (5 pm to time)", "9 am - 5 pm"),
        ("9 pm to (now in Tokyo to time)", "9 pm to 2:36 pm"),
        ("9 am - (now to time)", "9 am - 9:36 pm"),
        (
            "(now to time) Jan 5 Tokyo to UTC",
            "9:36 pm Jan 5 Tokyo to UTC",
        ),
        ("time until 3 pm + 1 month", "time until 3 pm"),
        ("3 pm Wednesday at time zone UTC", "tomorrow 3 pm to UTC"),
        ("3 pm December 30 at time zone UTC", "tomorrow 3 pm to UTC"),
        ("3 pm tomorrow in UTC", "tomorrow 3 pm to UTC"),
        (
            "tomorrow in Tokyo at midnight to UTC",
            "tomorrow in Tokyo + 0 hours to UTC",
        ),
        ("(local time tomorrow)", "now + 1 day"),
        ("local time tomorrow + 1 hour", "now + 1 day + 1 hour"),
        ("time until Jan 5 d+h", "time until Jan 5 in h+d"),
        ("time until midnight - 3 hours", "time until 9 pm"),
        ("time until (3 pm to time)", "time until 3 pm"),
        ("(today + 3 days) 15:00", "(today + 3 days) at 15:00"),
        ("3 days ago 3 pm", "3 days ago at 3 pm"),
        ("local time tomorrow", "now + 1 day"),
        ("today + 1 megasecond", "today + 1000000 seconds"),
        (
            "time until 3 pm in Tokyo time + 2 hours",
            "time until 5 pm in Tokyo time",
        ),
        (
            "time until 3 pm + 0 minutes in hours",
            "time until 3 pm in hours",
        ),
        ("time until 9 pm + 1 hour", "time until 10 pm"),
        (
            "time until tomorrow in days and hours",
            "2.4 hours in days and hours",
        ),
    ] {
        let actual = e.answer(query, &r);
        let expected = e.answer(equivalent, &r);
        assert!(!actual.answers.is_empty(), "{query} {:?}", actual.error);
        assert_eq!(actual.answers[0].text, expected.answers[0].text, "{query}");
        let line = actual.parsed.unwrap().text;
        assert_eq!(
            e.answer(&line, &r).answers.first().map(|a| &a.text),
            Some(&actual.answers[0].text),
            "{line}"
        );
    }
    r.now = "2027-01-01T23:00:00Z".parse().unwrap();
    for day in ["(Jan 1 + 1 day)", "Jan 2"] {
        let query = format!("Dec 31 3 pm to ({day} 3 pm) in hours");
        let shifted = e.answer(&query, &r);
        assert_eq!(shifted.answers[0].text, "48 h", "{query}");
        let line = shifted.parsed.unwrap().text;
        assert_eq!(e.answer(&line, &r).answers[0].text, "48 h", "{line}");
    }
    for clock in ["3 pm", "(3 pm to time)", "(now to time)"] {
        let query = format!("Dec 31 3 pm to ({clock} Jan 1 Pacific)");
        let result = e.answer(&query, &r);
        assert_eq!(result.answers[0].text, "24 h", "{query}");
        let line = result.parsed.unwrap().text;
        assert_eq!(e.answer(&line, &r).answers[0].text, "24 h", "{line}");
    }
    r.now = "2026-12-30T08:30:00Z".parse().unwrap();
    let early = e.answer("time until 11 pm + 2 hours", &r);
    assert_eq!(early.answers[0].text, "30 min");
    let line = early.parsed.unwrap().text;
    assert_eq!(e.answer(&line, &r).answers[0].text, "30 min", "{line}");
    let clock = e.answer("1.9 unix to time", &r);
    assert!(clock.answers[0].copies.iter().any(|c| c.text == "16:00:01"));
    r.now = "2026-12-01T12:00:00Z".parse().unwrap();
    for q in [
        "Tokyo 3 pm - 3 pm UTC",
        "Tokyo 3 pm - (3 pm UTC)",
        "3 pm Tokyo - (3 pm UTC)",
    ] {
        assert_eq!(
            e.answer(q, &r).answers.first().map(|a| a.text.as_str()),
            Some("−9 h"),
            "{q}"
        );
    }
}

#[test]
fn each_destination_supplies_its_own_endpoint() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for q in [
        "time until tomorrow in Birmingham",
        "from (today in Birmingham at noon) to midnight",
        "today in Birmingham + 1 hour",
        "9 pm to (now in Birmingham to time)",
        "from now to (now in Birmingham to time)",
        "1 am to (now in Birmingham to time)",
        "(now in Birmingham to time) to 2 am",
    ] {
        let response = e.answer(q, &r);
        assert!(
            response.menus.is_empty() && response.answers.len() == 2,
            "{q}"
        );
        let line = response.parsed.unwrap().text;
        let repeated = e.answer(&line, &r);
        let rows = |answers: &[unitcast::Answer]| {
            answers
                .iter()
                .map(|a| (a.text.clone(), a.copies.clone()))
                .collect::<Vec<_>>()
        };
        assert_eq!(rows(&response.answers), rows(&repeated.answers), "{line}");
        for place in ["Birmingham, United Kingdom", "Birmingham, Alabama"] {
            let answer = e.answer(&q.replace("Birmingham", place), &r);
            let expected = &answer.answers[0];
            assert!(
                response
                    .answers
                    .iter()
                    .any(|a| a.text == expected.text && a.copies == expected.copies),
                "{q} {place} {:?}",
                response.answers
            );
        }
    }
}

#[test]
fn a_place_introduces_a_clock_with_or_without_a_date() {
    for line in include_str!("fixtures/place_clocks.txt").lines() {
        let fields = line.split(" | ").collect::<Vec<_>>();
        let [code, weekday, tomorrow, afternoon, night]: [&str; 5] = fields.try_into().unwrap();
        let e = engine(&[code], "en");
        let mut r = request(code);
        r.zone = "Asia/Tokyo".into();
        for (day, date) in [
            (weekday, "January 4, 2027"),
            (tomorrow, "December 31, 2026"),
        ] {
            for (phrase, time) in [(afternoon, "6:00"), (night, "12:00")] {
                let q = format!("{day} {phrase}");
                let answer = e.answer(&q, &r);
                let when = format!("{date}, {time}");
                assert!(
                    answer
                        .answers
                        .first()
                        .is_some_and(|a| a.text.contains(&when) && a.text.contains("London")),
                    "{q} {:?} {:?}",
                    answer.parsed,
                    answer.error
                );
            }
        }
    }
}
