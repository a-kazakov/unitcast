#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::{engine, request};

#[test]
fn names_for_money_work_without_a_second_language() {
    for (language, text, key, value) in [
        ("de", "100 Zloty in Euro", "PLN", "22.53"),
        ("es", "800 bahts en euros", "THB", "22.02"),
        ("es", "2 millones de wones en euros", "KRW", "1,407.96"),
        ("ar", "1000 بات باليورو", "THB", "27.52"),
        ("ko", "50스위스프랑을 유로로", "CHF", "54.13"),
    ] {
        let e = engine(&[language], language);
        let result = e.answer(text, &request("en"));
        assert_eq!(result.error, None, "{text}");
        assert_eq!(result.units, [key, "EUR"], "{text}");
        assert_eq!(result.answers[0].number, value, "{text}");
        assert_eq!(result.answers[0].key.as_deref(), Some("EUR"), "{text}");
    }
}

#[test]
fn spoon_sizes_follow_the_language_and_can_be_changed_in_the_menu() {
    for (language, text, metric, other, expected) in [
        (
            "de",
            "3 Esslöffel in ml",
            "metric-tablespoon",
            "tablespoon",
            "45",
        ),
        (
            "de",
            "3 Teelöffel in ml",
            "metric-teaspoon",
            "teaspoon",
            "15",
        ),
        (
            "ja",
            "大さじ3は何ml",
            "metric-tablespoon",
            "tablespoon",
            "45",
        ),
        ("ja", "小さじ3 → ml", "metric-teaspoon", "teaspoon", "15"),
        (
            "ar",
            "3 ملاعق كبيرة → ml",
            "metric-tablespoon",
            "tablespoon",
            "45",
        ),
        (
            "ar",
            "3 ملاعق صغيرة → ml",
            "metric-teaspoon",
            "teaspoon",
            "15",
        ),
    ] {
        let e = engine(&[language], language);
        let mut r = request(language);
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert_eq!(result.units[0], metric, "{text}");
        assert_eq!(result.answers[0].number, expected, "{text}");
        let other_id = format!("1*{other}^1");
        let menu = result
            .menus
            .iter()
            .find(|m| m.options.iter().any(|option| option.reading == other_id));
        assert!(menu.is_some(), "{text}: {:?}", result.menus);
        let menu = menu.unwrap();
        assert_eq!(menu.selected, format!("1*{metric}^1"));
        r.picks = vec![unitcast::Pick {
            start: menu.span.start,
            end: menu.span.end,
            reading: other_id,
            default: false,
        }];
        let earlier = e.answer(text, &r);
        assert_eq!(earlier.units[0], other, "{text}");
        assert_ne!(earlier.answers[0].number, expected, "{text}");
    }
    let e = engine(&["en"], "en");
    let r = request("en");
    assert_eq!(
        e.answer("3 tablespoons in ml", &r).answers[0].number,
        "44.36"
    );
    assert_eq!(
        e.answer("3 metric tablespoons in ml", &r).answers[0].number,
        "45"
    );
}

#[test]
fn arabic_feddans_are_distinct_from_acres() {
    let e = engine(&["ar"], "ar");
    let r = request("ar");
    for (text, unit, number) in [
        ("5 أفدنة", "feddan", None),
        ("5 أفدنة → m²", "feddan", Some("21,000")),
        ("1 فدان → m²", "feddan", Some("4,200")),
        ("1 فدان إنجليزي → m²", "acre", Some("4,046.86")),
    ] {
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert_eq!(result.units[0], unit, "{text}");
        if let Some(expected) = number {
            assert_eq!(result.answers[0].number, expected, "{text}");
        }
    }
}

#[test]
fn a_prefix_can_attach_to_an_abbreviation_that_contains_quotes() {
    let e = engine(&["he"], "en");
    let r = request("he");
    for (text, line) in [
        ("5 מייל בק״מ", "5 miles → kilometers"),
        ("5 מייל בק\"מ", "5 miles → kilometers"),
        ("12 ש\"ח לק\"ג", "12 ILS/kilogram"),
    ] {
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert_eq!(result.parsed.unwrap().text, line, "{text}");
    }
}

#[test]
fn a_requested_fraction_is_reduced_and_can_be_copied() {
    for (code, text, shown, copy) in [
        ("es", "0,375 como fracción", "3/8", "3/8"),
        ("ar", "0.375 ككسر", "3/8", "3/8"),
        ("en", "-0.125 as a fraction", "−1/8", "-1/8"),
    ] {
        let e = engine(&[code], code);
        let r = request(code);
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        let answer = &result.answers[0];
        assert_eq!(answer.text, shown);
        assert_eq!(answer.rounded_at, None);
        assert!(answer.copies.iter().any(|way| way.text == copy));
        let parsed = result.parsed.unwrap();
        let again = e.answer(&parsed.text, &r);
        assert_eq!(again.answers, result.answers, "{}", parsed.text);
    }
}

#[test]
fn a_range_ending_can_also_introduce_a_denominator() {
    // The suffix used after a deadline also means "for" between amounts.
    let e = engine(&["ne"], "en");
    let r = request("ne");
    let by_word = e.answer("12 EURसम्म 5 घण्टा बराबर EUR पर घण्टा", &r);
    let by_sign = e.answer("12 EUR / (5 घण्टा) → EUR/घण्टा", &r);
    assert_eq!(by_word.error, None);
    assert_eq!(by_word.answers[0].number, "2.40");
    assert_eq!(by_word.answers[0].text, by_sign.answers[0].text);
}

// A later word can be the first one to trigger accent folding for the whole phrase.
#[test]
fn longer_phrases_survive_a_change_in_accent_folding() {
    let e = engine(&["vi"], "vi");
    for (text, unit) in [
        ("5 franc Thụy Sĩ", "CHF"),
        ("5 rupee Ấn Độ", "INR"),
        ("5 trọng lượng mặt trời", "solar-mass"),
    ] {
        let result = e.answer(text, &request("en"));
        assert_eq!(result.units, [unit], "{text}");
    }
}

#[test]
fn a_prefix_can_attach_to_the_first_word_of_a_longer_unit() {
    let e = engine(&["ar"], "en");
    let r = request("ar");
    let expected = e.answer("12 هرتز → ملي ثانية", &r);
    assert_eq!(expected.units, ["hertz", "millisecond"]);
    for text in [
        "12 هرتز بالملي ثانية",
        "12 هرتز للملي ثانية",
        "12 هرتز بالملي ث",
    ] {
        let result = e.answer(text, &r);
        assert_eq!(result.units, expected.units, "{text}");
        assert_eq!(
            result.answers[0].number, expected.answers[0].number,
            "{text}"
        );
    }
}

#[test]
fn the_word_for_subtraction_does_not_replace_an_angle_unit_before_a_plus_sign() {
    let r = request("en");
    for languages in [["en", "af"], ["af", "en"]] {
        let e = engine(&languages, "en");
        let result = e.answer("atan(1) + 30 min + 1 deg", &r);
        assert_eq!(
            result.parsed.unwrap().text,
            "atan(1) + 30 arcminutes + 1 degree"
        );
        assert_eq!(result.answers[0].text, "2,790′");
        if languages[0] == "af" {
            assert_eq!(e.answer("5 min 3", &r).answers[0].number, "2");
        }
    }
}

#[test]
fn a_divisor_before_a_sign_cannot_negate_the_following_amount() {
    for languages in [["en", "af"], ["af", "en"]] {
        let e = engine(&languages, "en");
        let r = request("en");
        for text in ["5 L/min + 5 L", "5 kg/min - 10 kg", "5 L per min + 5 L"] {
            assert_eq!(
                e.answer(text, &r).error.map(|e| e.reason),
                Some(unitcast::Reason::IncompatibleUnits),
                "{languages:?} {text}"
            );
        }
        assert_eq!(
            e.answer("5 L/min + 5 L/min", &r).answers[0].text,
            "10 L/min"
        );
        assert_eq!(e.answer("5 / minus +5", &r).answers[0].number, "−1");
    }
}

#[test]
fn a_number_word_can_supply_the_count_of_a_denominator_in_another_language() {
    let r = request("en");
    for languages in [["en", "ca"], ["ca", "en"]] {
        let e = engine(&languages, "en");
        let amount = e.answer("10 grams per cent grams", &r);
        assert_eq!(amount.parsed.unwrap().text, "10 grams ÷ 100 grams");
        assert_eq!(amount.answers[0].number, "0.1");
        assert_eq!(e.answer("20 per cent de 500", &r).answers[0].number, "100");
        assert_eq!(
            e.answer("5 cent in eur", &r).answers[0].key.as_deref(),
            Some("EUR")
        );
    }
}

#[test]
fn a_compound_spelling_can_teach_a_language_without_changing_its_operands() {
    let r = request("en");
    for (language, text, expected) in [
        ("de", "1.5m m2", vec!["de"]),
        ("sl", "30 psi * 6 in2 in lbf", vec!["sl"]),
        ("es", "100 m / 9.58 s in km/h", vec!["es"]),
        ("ko", "1 cord in m3", vec!["ko"]),
        ("ja", "55 miles per hour in km/h", vec!["en", "ja"]),
        ("de", "10 km → mi", vec![]),
        ("es", "5 uk gal in l", vec![]),
    ] {
        let e = engine(&["en", language], "en");
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{language} {text}");
        assert_eq!(result.languages, expected, "{language} {text}");
    }
}

#[test]
fn words_inside_a_place_name_keep_their_language_evidence() {
    let r = request("en");
    for (language, text, expected) in [
        ("ar", "3 pm St Petersburg", vec!["en"]),
        ("ar", "3 pm St. Petersburg", vec!["en"]),
        ("es", "3 pm Rio de Janeiro", vec!["es"]),
        ("es", "3 pm Las Vegas", vec!["es"]),
        // The first word also names a place in Lithuanian.
        ("lt", "3 pm Los Angeles", vec!["lt"]),
        ("de", "3 pm St. Petersburg", vec!["de"]),
        ("de", "3 pm St Petersburg", vec![]),
        // Here the abbreviation with the dot is a word of its own.
        ("nl", "3 pm St. Petersburg", vec!["nl"]),
    ] {
        let e = engine(&["en", language], "en");
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{language} {text}");
        assert_eq!(result.languages, expected, "{language} {text}");
    }
}

#[test]
fn a_shorter_parse_keeps_the_language_of_overlapping_spellings() {
    let r = request("en");
    for language in ["de", "es", "ja", "ko"] {
        let e = engine(&["en", language], "en");
        for text in ["40deg21m3s", "-40deg21m3s"] {
            let result = e.answer(text, &r);
            assert_eq!(result.error, None, "{language} {text}");
            assert_eq!(result.languages, [language], "{language} {text}");
        }
    }
}

#[test]
fn a_shared_connector_alone_does_not_teach_a_language() {
    let r = request("en");
    let e = engine(&["sl", "en"], "en");
    let first = engine(&["en", "sl"], "en");
    // The English conversion word is also a Slovenian conjunction.
    for text in [
        "0 K in F",
        "8 oz + 1 lb in oz",
        "1 oz in g",
        "5 kg/s in lb/min",
        "1,500 m to km",
    ] {
        for app in [&e, &first] {
            let result = app.answer(text, &r);
            assert_eq!(result.error, None, "{text}");
            assert!(result.languages.is_empty(), "{text}");
        }
    }
    assert!(
        e.answer("how much is 100 eur in usd", &r)
            .languages
            .is_empty()
    );
    assert_eq!(e.answer("100 euros in dollars", &r).languages, ["en"]);
    let combined = e.answer("1.500 km in m", &r);
    assert!(combined.languages.is_empty());
    assert!(combined.many_targets);
    assert_eq!(combined.answers.len(), 2);
    assert_eq!(combined.readings.len(), 1);
    assert_eq!(combined.units, ["kilometer"]);
    assert_eq!(
        combined.parsed.unwrap().text,
        "1.500 kilometers → in + meters"
    );
    let plain = first.answer("1.500 km in m", &r);
    assert_eq!(plain.parsed.unwrap().text, "1.500 kilometers → meters");
    assert_eq!(plain.readings.len(), 1);
    // Either order offers the list reading as well as the conversion.
    for engine in [&e, &first] {
        let result = engine.answer("half a mile in feet", &r);
        assert_eq!(result.readings.len(), 1);
        assert_eq!(result.readings[0].start, 12);
    }
}

#[test]
fn a_conversion_marker_at_the_end_of_a_target_list_can_only_be_a_unit() {
    let r = request("en");
    for languages in [["sl", "en"], ["en", "sl"]] {
        let e = engine(&languages, "en");
        for text in [
            "176 cm ft+in",
            "176 cm ft in",
            "176 cm to ft, in",
            "176 cm to ft+in",
            "176 cm to ft in",
            "176 cm in ft in",
        ] {
            let result = e.answer(text, &r);
            let line = result.parsed.unwrap().text;
            assert!(
                matches!(
                    line.as_str(),
                    "176 centimeters → feet + inches" | "176 centimeters → inches + feet"
                ),
                "{languages:?} {text}: {line}"
            );
            assert_eq!(
                result.answers[0].text, "5 ft 9.29 in",
                "{languages:?} {text}"
            );
            assert!(result.languages.is_empty(), "{text}");
        }
        assert!(e.answer("176 cm to in+ft", &r).languages.is_empty());
    }
}

#[test]
fn history_counts_the_words_kept_in_the_expression() {
    let r = request("en");
    for (language, text) in [
        ("de", "was ist 2+2"),
        ("es", "cuánto es 2+2"),
        ("ar", "كم يساوي 2+2"),
    ] {
        let e = engine(&[language], "en");
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert!(result.languages.is_empty(), "{language} {text}");
    }
}

#[test]
fn a_case_sensitive_zone_marker_does_not_hide_the_language_of_a_preposition() {
    let r = request("en");
    for codes in [["cs", "en"], ["en", "cs"]] {
        let e = engine(&codes, "en");
        for text in ["20 % z 500", "20% z 500"] {
            let result = e.answer(text, &r);
            assert_eq!(result.answers[0].number, "100");
            assert_eq!(result.languages, ["cs"], "{text}");
        }
    }
}

#[test]
fn alternatives_that_are_numbers_do_not_choose_a_language_for_a_connector() {
    // The conversion word in English is also a number in Danish.
    let e = engine(&["da", "en"], "en");
    let r = request("en");
    for text in ["350F to C", "1,500 m to km", "9:15 to 17:45 in h"] {
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert!(result.languages.is_empty(), "{text}");
    }
}

#[test]
fn language_evidence_includes_partial_spellings_within_longer_names() {
    let r = request("en");
    for (language, text, expected) in [
        // The prefix and the two-word name also exist separately in Danish.
        ("da", "8 US fluid ounces → liters", vec![]),
        // The unit word also names a time zone in Czech.
        ("cs", "asin(0.5) in sec", vec![]),
        // Only the inner word or punctuation belongs to this language.
        ("az", "sample var(5 kg, 7 kg)", vec!["az"]),
        ("az", "-i", vec!["az"]),
    ] {
        let e = engine(&["en", language], "en");
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert_eq!(result.languages, expected, "{text}");
    }
}

#[test]
fn a_stated_duration_can_be_a_name_in_only_one_of_the_languages() {
    // The day word itself is shared with Filipino but the printed month
    // length also includes a number, making the whole name distinctive.
    let r = request("en");
    for codes in [["en", "fil"], ["fil", "en"]] {
        let e = engine(&codes, "en");
        assert_eq!(e.answer("8 * 4 Mbps * 30 days in TB", &r).languages, ["en"]);
        assert!(
            e.answer("1 foot per 3 days in mm/h", &r)
                .languages
                .is_empty()
        );
    }
}

#[test]
fn a_percentage_operator_can_resolve_a_contested_connector() {
    // The Estonian conversion word can also add a percentage in English.
    let e = engine(&["et", "en"], "en");
    let r = request("en");
    for text in ["8% on $50", "20% on 80"] {
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert!(result.languages.is_empty(), "{text}");
    }
}

#[test]
fn a_numeric_suffix_has_to_match_the_letters_in_the_query() {
    // Folding Slovak accents would turn the name into a scale suffix.
    let r = request("en");
    for codes in [["en", "sk"], ["sk", "en"]] {
        let e = engine(&codes, "en");
        for text in ["5 míľ v km", "5 míľ na km", "preveď 5 míľ na kilometre"] {
            let result = e.answer(text, &r);
            assert_eq!(result.languages, ["sk"], "{text}");
            assert_eq!(result.answers[0].key.as_deref(), Some("kilometer"));
        }
    }
}

#[test]
fn a_range_marker_can_resolve_two_conversion_words() {
    // Polish and English both know this connector. Only one uses it
    // between the endpoints of a clock range.
    let e = engine(&["pl", "en"], "en");
    let r = request("en");
    assert!(e.answer("9:15 to 17:45 in h", &r).languages.is_empty());
    assert!(e.answer("1,500 m to km", &r).languages.is_empty());
}

#[test]
fn an_optional_ending_does_not_teach_a_language_after_a_complete_interval() {
    let r = request("en");
    for (code, first, ending) in [
        ("tr", "9:00'dan 17:30", "'a kadar"),
        ("uz", "9:00 dan 17:30", " gacha"),
    ] {
        let complete = format!("{first}{ending}");
        for languages in [["en", code], [code, "en"]] {
            let e = engine(&languages, "en");
            let result = e.answer(&complete, &r);
            assert_eq!(result.error, None, "{complete}");
            assert!(result.languages.is_empty(), "{complete}");
        }
        let one = engine(&[code], "en");
        assert_eq!(one.answer(&complete, &r).languages, [code]);
    }
}

#[test]
fn an_article_after_a_fraction_stays_inside_the_number() {
    let r = request("en");
    for (other, text) in [
        ("ca", "half a million usd"),
        ("ca", "half a dozen items"),
        ("gl", "half a mile in feet"),
    ] {
        for codes in [["en", other], [other, "en"]] {
            let result = engine(&codes, "en").answer(text, &r);
            assert_eq!(result.error, None, "{text}");
            assert!(result.readings.is_empty(), "{text}");
        }
    }
}

#[test]
fn competing_conjunctions_follow_a_mixed_quantity_or_a_conversion() {
    let r = request("en");
    let e = engine(&["en", "sl"], "en");
    let result = e.answer("5 ft 3 in in cm", &r);
    assert_eq!(
        result.parsed.unwrap().text,
        "5 feet + 3 inches → centimeters"
    );
    assert_eq!(result.menus.len(), 1);
    assert_eq!(
        result.menus[0].options[1].name,
        "5 feet + 3 inches → inches + centimeters"
    );
    for pair in [["en", "sl"], ["sl", "en"]] {
        let result = engine(&pair, "en").answer("5 km to ft in cm", &r);
        assert_eq!(result.menus.len(), 1);
        assert_eq!(result.menus[0].options.len(), 2);
    }
}

#[test]
fn a_conjunction_can_replace_a_word_for_price_or_time() {
    let r = request("en");
    let answer = engine(&["en", "fil"], "en").answer("2 weeks at 8 hours/1 day", &r);
    assert!(answer.languages.is_empty());
    let answer = engine(&["it", "en"], "en").answer("50% in decimal", &r);
    assert_eq!(answer.languages, ["en"]);
}

#[test]
fn a_local_rate_name_does_not_hide_a_reading_of_the_target() {
    let e = engine(&["en", "az"], "en");
    let response = e.answer("0.5 * 9.8 m/s^2 * (3 s)^2 in m", &request("en"));
    assert_eq!(response.answers[0].text, "44.1 m");
    assert!(response.menus.is_empty());
    assert_eq!(response.readings.len(), 1);
    assert_eq!(
        (response.readings[0].start, response.readings[0].end),
        (29, 30)
    );
}

#[test]
fn the_source_of_a_rate_excludes_an_attached_particle() {
    for (code, text, source) in [
        ("zh", "5元每公斤", "公斤"),
        ("zh", "每小时60公里", "每小时"),
        ("kn", "5 ಮೈಲಿಯನ್ನು ಕಿಲೋಮೀಟರ್‌ಗೆ ಬದಲಿಸಿ", "ಕಿಲೋಮೀಟರ್‌"),
        ("da", "90 km i timen i m/s", "km i timen"),
        ("ko", "시간당 만원씩 8시간", "시간"),
        ("km", "5000 រៀលក្នុងមួយគីឡូជាដុល្លារ", "គីឡូ"),
        ("bn", "৫ সপ্তাহে কত দিন", "সপ্তাহ"),
        ("hy", "2,5 լիտրը քանի մլ է", "լիտր"),
        (
            "hy",
            "30 քառակուսի մետրը քանի քառակուսի ֆուտ է",
            "քառակուսի մետր",
        ),
    ] {
        let line = engine(&[code], "en")
            .answer(text, &request(code))
            .parsed
            .unwrap();
        assert!(
            line.segments
                .iter()
                .any(|s| s.source.text(text) == Some(source)),
            "{text} {line:?}"
        );
    }
}

#[test]
fn an_explicit_question_keeps_its_language_next_to_an_unrelated_scale() {
    let r = request("tr");
    for pair in [["tr", "en"], ["en", "tr"]] {
        let answer = engine(&pair, "en").answer("1 milde kaç km var", &r);
        assert_eq!(answer.answers[0].text, "1,61 km");
        assert_eq!(answer.languages, ["tr"]);
    }
}

#[test]
fn an_implied_count_keeps_the_word_that_supplied_the_number() {
    for (code, text, source) in [
        ("ru", "83112 + полчаса в минутах", "полчаса"),
        ("it", "mezz'ora in minuti", "mezz"),
        ("rm", "in'ura e 20 minutas", "in"),
        ("hi", "एक घंटे में कितने मिनट", "एक"),
        ("fil", "ilang gramo ang isang libra", "isang"),
        ("hu", "hány gramm egy font", "font"),
    ] {
        let line = engine(&[code], "en")
            .answer(text, &request(code))
            .parsed
            .unwrap();
        let index = usize::from(text.contains('+'));
        assert_eq!(
            line.segments[index].source.text(text),
            Some(source),
            "{text}"
        );
    }
}

#[test]
fn a_silent_article_in_a_question_leaves_the_amount_on_the_unit() {
    for pair in [["en", "eu"], ["eu", "en"]] {
        let text = "how many smoots in a mile";
        let response = engine(&pair, "en").answer(text, &request("en"));
        assert!(response.menus.is_empty());
        assert_eq!(
            response.parsed.unwrap().segments[0].source.text(text),
            Some("mile")
        );
    }
}

#[test]
fn a_repeated_target_can_have_a_question_word_between_its_parts() {
    for (code, text, source) in [
        (
            "sw",
            "dola 100 ni shilingi ngapi za Kenya",
            "shilingi ngapi za Kenya",
        ),
        ("ko", "화씨 100도는 섭씨 몇 도", "도는 섭씨 몇 도"),
    ] {
        let line = engine(&[code], "en")
            .answer(text, &request(code))
            .parsed
            .unwrap();
        assert_eq!(
            line.segments.last().unwrap().source.text(text),
            Some(source),
            "{text}"
        );
    }
}

#[test]
fn a_final_apostrophe_is_part_of_a_name_and_not_a_contraction() {
    let text = "כמה ס\"מ באינץ'";
    let line = engine(&["he"], "en")
        .answer(text, &request("he"))
        .parsed
        .unwrap();
    assert_eq!(line.segments[0].source.text(text), Some("אינץ'"));
}

#[test]
fn a_scale_next_to_a_number_can_start_a_counted_name() {
    let text = "ötezer forint euróban";
    let answer = engine(&["hu"], "en").answer(text, &request("hu"));
    let line = answer.parsed.unwrap();
    assert_eq!(line.segments[0].source.text(text), Some("öt"));
    assert_eq!(line.segments[1].source.text(text), Some("ezer forint"));
    assert!(answer.menus.is_empty());
}

#[test]
fn a_local_power_can_have_a_different_spelling_from_a_complete_name() {
    let text = "80 ម២";
    let line = engine(&["km"], "en")
        .answer(text, &request("km"))
        .parsed
        .unwrap();
    assert_eq!(line.segments[1].source.text(text), Some("ម"));
}

#[test]
fn an_explicit_temperature_scale_resolves_the_repeated_suffix() {
    for (code, text, target) in [
        ("ko", "화씨 100도는 섭씨 몇 도", "celsius"),
        ("ko", "섭씨 37도를 화씨로", "fahrenheit"),
        ("ja", "摂氏20度を華氏に", "fahrenheit"),
        ("zh", "摄氏37度是多少华氏度", "fahrenheit"),
    ] {
        let response = engine(&[code], "en").answer(text, &request(code));
        assert_eq!(response.answers[0].key.as_deref(), Some(target), "{text}");
        assert!(response.menus.is_empty(), "{text}");
        assert!(response.readings.is_empty(), "{text}");
    }
}

#[test]
fn an_unavailable_divisor_is_not_offered_as_a_conversion() {
    let app = engine(&["is"], "is");
    let query = "(100 gráður á fahrenheit í celsíus) / 34043";
    let mut r = request("is");
    let response = app.answer(query, &r);
    assert_eq!(
        response.error.map(|e| e.reason),
        Some(unitcast::Reason::IncompatibleUnits)
    );
    assert!(response.units.is_empty());
    assert!(response.menus.is_empty());
    r.picks
        .push(unitcast::Pick::decode("5:11:1*fahrenheit^1").unwrap());
    assert_eq!(
        app.answer(query, &r).error.map(|e| e.reason),
        Some(unitcast::Reason::IncompatibleUnits)
    );
}

#[test]
fn a_unit_price_must_match_the_measured_amount() {
    let e = engine(&["ar"], "en");
    let mut r = request("ar");
    let q = "500 غرام ب10 دولار للكيلو";
    let answer = e.answer(q, &r);
    assert_eq!(answer.answers[0].text, "5.00 USD");
    assert!(answer.menus.iter().all(|m| m.span.text(q) != Some("كيلو")));
    r.favourites =
        unitcast::Scores::decode(&format!("17.0\t{}\tkilometer", r.now.as_millisecond()));
    let grouped = e.answer(&format!("({q}) / 10"), &r);
    assert!(
        grouped
            .menus
            .iter()
            .all(|m| m.options.iter().all(|o| o.name != "kilometers"))
    );
    assert_eq!(grouped.answers[0].text, "0.50 USD");
    for text in [
        "500 غرام ب10 دولار في كيلومتر",
        "500 غرام ب10 دولار لكل كيلومتر",
    ] {
        assert!(e.answer(text, &r).error.is_some());
    }
}

#[test]
fn an_article_in_a_question_does_not_divide_its_answer() {
    for pair in [["en", "es"], ["es", "en"]] {
        let a = engine(&pair, "en").answer("how many feet in a mile", &request("en"));
        assert!(a.menus.is_empty());
        assert_eq!(a.parsed.unwrap().text, "1 mile → feet");
    }
    for pair in [["en", "cs"], ["cs", "en"]] {
        let a = engine(&pair, "en").answer("feet in a mile", &request("en"));
        assert_eq!(a.parsed.unwrap().text, "1 mile → feet");
        assert!(a.menus.is_empty());
    }
}

#[test]
fn a_joined_minor_amount_can_end_at_a_shared_conversion_word() {
    let text = "5'11 in cm";
    let r = request("en");
    for code in ["be", "kk", "ky", "mn", "ru", "uk"] {
        let answer = engine(&[code, "en"], "en").answer(text, &r);
        assert_eq!(
            answer.parsed.unwrap().segments[3].source.text(text),
            Some("11"),
            "{code}"
        );
        assert!(answer.languages.is_empty(), "{code}");
    }
    let local = engine(&["ar", "en"], "en").answer(text, &r);
    assert_eq!(
        local.parsed.unwrap().segments[3].source.text(text),
        Some("in")
    );
    assert!(local.languages.is_empty());
}

#[test]
fn a_relative_date_can_compete_with_a_rate_when_its_article_also_converts() {
    let mut r = request("en");
    for pair in [["en", "es"], ["es", "en"]] {
        let e = engine(&pair, "en");
        let answer = e.answer("in a week", &r);
        assert_eq!(answer.menus.len(), 1);
        assert_eq!(answer.menus[0].options[1].name, "inches");
        r.picks
            .push(unitcast::Pick::decode("0:2:1*inch^1").unwrap());
        assert_eq!(
            e.answer("in a week", &r).parsed.unwrap().text,
            "1 inch/week"
        );
        assert_eq!(
            e.answer("in a mile", &r).parsed.unwrap().text,
            "1 inch → miles"
        );
        r.picks.clear();
    }
    assert!(
        engine(&["en"], "en")
            .answer("in a week", &r)
            .menus
            .is_empty()
    );
}

#[test]
fn a_conversion_button_preserves_scope_across_rate_connectors() {
    let e = engine(&["en"], "en");
    let text = "1.5 years over (1 usd + 2 eur)/mo per 1.5 years";
    let r = request("en");
    let a = e.answer(text, &r);
    let word = a
        .buttons
        .unwrap()
        .into_iter()
        .find(|w| w.text == "yr/USD")
        .unwrap();
    let edited = e.answer(&format!("{text} {}", word.text), &r);
    assert_eq!(
        edited.parsed.unwrap().text,
        format!("{} → years (365 days)/USD", a.parsed.unwrap().text)
    );
}

#[test]
fn a_target_after_a_fraction_can_be_marked_in_another_language() {
    let r = request("en");
    let ask =
        |codes: &[&str], text: &str| engine(codes, "en").answer(text, &r).parsed.unwrap().text;
    // An inflected locative and a written plural coincide without accents.
    assert_eq!(
        ask(&["en", "lv"], "an hour and a half minutes"),
        "1 hour + (1 ÷ 2) hours → minutes"
    );
    assert_eq!(
        ask(&["en"], "an hour and a half minutes"),
        "1 hour + (1 ÷ 2) minutes"
    );
    // The fractional suffix completes the amount before an adjacent target.
    assert_eq!(
        ask(&["mn"], "хоёр цаг хагас хоног"),
        "2 hours + 0.5 hours → days"
    );
}

#[test]
fn an_exact_rate_target_takes_precedence_over_an_unrelated_denominator() {
    let a = engine(&["en"], "en").answer(
        "1 month over 1/3 / 0.5 month over 1/3 * 3 days min",
        &request("en"),
    );
    assert_eq!(a.answers[0].key.as_deref(), Some("minute"));
}

#[test]
fn a_compound_name_keeps_a_compound_target() {
    let a = engine(&["en"], "en").answer("-40 / in lbf N·m⁻¹", &request("en"));
    assert_eq!(a.parsed.unwrap().text, "−40/inch-pound → newton-meter^-1");
}

#[test]
fn a_reversed_price_can_end_in_the_requested_time_unit() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for text in ["5 USD/mo in 20 USD", "20 USD / (5 USD/mo) in months"] {
        let a = e.answer(text, &r);
        assert_eq!(a.answers[0].text, "4 mo");
        assert_eq!(a.menus[0].selected, "1*month^1");
    }
}

#[test]
fn an_argument_unit_does_not_become_a_denominator_after_rounding() {
    let e = engine(&["en"], "en");
    let a = e.answer(
        "10 cun in chi in round(atan(1)/pi * 180°) ft",
        &request("en"),
    );
    assert_eq!(a.answers[0].key.as_deref(), Some("foot"));
}

#[test]
fn attached_markers_leave_readings_and_picks_on_the_visible_unit() {
    for (code, query, stem, alternate, expected) in [
        (
            "bn",
            "২ বছরে কত মাস",
            "বছর",
            "1*year-366^1",
            "2 × 366 days → months (30 days)",
        ),
        ("bn", "মাসে কত দিন", "মাস", "1*month-31^1", "31 days → days"),
        (
            "km",
            "5000 រៀលមួយគីឡូ",
            "គីឡូ",
            "1*kilometer^1",
            "5000 KHR/kilometer",
        ),
    ] {
        let e = engine(&[code], "en");
        let mut r = request(code);
        let a = e.answer(query, &r);
        let menu = a
            .menus
            .iter()
            .find(|m| m.span.text(query) == Some(stem))
            .unwrap();
        assert!(menu.options.iter().any(|o| o.reading == alternate));
        r.picks.push(
            unitcast::Pick::decode(&format!(
                "{}:{}:{alternate}",
                menu.span.start, menu.span.end
            ))
            .unwrap(),
        );
        assert_eq!(e.answer(query, &r).parsed.unwrap().text, expected);
    }
}

#[test]
fn a_written_rate_target_can_disambiguate_a_numeric_suffix() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, expected) in [
        (
            "5 L in 300k L/km",
            "5 liters ÷ 300 kilometers → liters/kilometer",
        ),
        (
            "5 L in 300k L/100 km",
            "5 liters ÷ 300 kilometers → liters/100 kilometers",
        ),
        ("3 km in 5k km/h", "3 kilometers ÷ 5000 kilometers/hour"),
    ] {
        assert_eq!(e.answer(text, &r).parsed.unwrap().text, expected);
    }
}

#[test]
fn a_count_before_conversion_needs_a_target_marker() {
    let e = engine(&["en"], "en");
    let r = request("en");
    assert_eq!(
        e.answer("3 kg at 2 EUR by 80 USD", &r).parsed.unwrap().text,
        "3 kilograms × ((2 EUR × 80 USD)/kilogram)"
    );
    assert_eq!(
        e.answer("3 kg at 2 EUR by 80 in USD", &r)
            .parsed
            .unwrap()
            .text,
        "3 kilograms × ((2 EUR × 80)/kilogram) → USD"
    );
    assert_eq!(
        e.answer("3 kg at 2 EUR * 80 USD", &r).parsed.unwrap().text,
        "3 kilograms × 2 EUR/kilogram × 80 USD"
    );
    let e = engine(&["bs"], "en");
    assert_eq!(
        e.answer("3 kg po 2 eura popust 20% na 80 GBP", &r)
            .parsed
            .unwrap()
            .text,
        "3 kilograms × ((2 EUR − 20% × 2 EUR)/kilogram) ÷ 80 GBP"
    );
    assert_eq!(
        e.answer("3 kg po 2 eura popust 20% na 80 u GBP", &r)
            .parsed
            .unwrap()
            .text,
        "3 kilograms × (((2 EUR − 20% × 2 EUR) × 80)/kilogram) → GBP"
    );
}

#[test]
fn a_rate_word_can_change_from_multiplication_to_division_with_the_unit() {
    for (language, text, pick, relation) in [
        (
            "da",
            "150 kr/t i 8 timer",
            "7:8:1*tonne^1",
            "150 DKK/metric ton ÷ 8 hours",
        ),
        ("sk", "3 ks po 5 €", "2:4:1*MMK^1", "3 MMK ÷ 5 EUR"),
    ] {
        let e = engine(&[language], "en");
        let mut r = request("en");
        let alternate = unitcast::Pick::decode(pick).unwrap();
        let result = e.answer(text, &r);
        assert!(
            result.menus.iter().any(|m| {
                m.span.start == alternate.start
                    && m.span.end == alternate.end
                    && m.options.iter().any(|o| o.reading == alternate.reading)
            }),
            "{text}: {:?}",
            result.menus
        );
        r.picks.push(alternate);
        assert_eq!(e.answer(text, &r).parsed.unwrap().text, relation);
    }
}

#[test]
fn cancelling_a_written_price_does_not_offer_an_unrelated_denominator() {
    for (language, text, old_alternative, amount) in [
        ("ka", "3 ლარი ლიტრზე * 40 ლიტრი", "1*liter^-1", "GEL"),
        ("my", "တစ်ကီလိုကို ၃၀၀၀ ကျပ် * ၅ ကီလို", "1*kilometer^1", "MMK"),
    ] {
        let e = engine(&[language], "en");
        let value = e.answer(text, &request("en"));
        assert_eq!(value.answers[0].key.as_deref(), Some(amount), "{text}");
        assert!(
            !value
                .menus
                .iter()
                .flat_map(|m| &m.options)
                .any(|o| o.reading == old_alternative),
            "{text}: {:?}",
            value.menus
        );
    }
    let e = engine(&["en", "hu"], "en");
    let value = e.answer("3 gallons at 350 sq ft/gallon", &request("en"));
    assert_eq!(value.answers[0].key.as_deref(), Some("foot^2"));
    assert!(
        !value
            .menus
            .iter()
            .flat_map(|m| &m.options)
            .any(|o| o.reading == "1*HUF^1")
    );
}

#[test]
fn repeating_a_unit_in_a_rate_preserves_a_compound_target() {
    let e = engine(&["en"], "en");
    let text = "300k K * (51.5 lb - 50 lb) at $25/lb";
    let r = request("en");
    let a = e.answer(text, &r);
    let buttons = a.buttons.unwrap();
    assert_eq!(buttons.len(), 7);
    for button in buttons {
        let value = e.answer(&format!("{text} {}", button.text), &r);
        assert_eq!(value.answers[0].key.as_ref(), Some(&button.key));
        assert!(
            value
                .parsed
                .unwrap()
                .text
                .starts_with(&a.parsed.as_ref().unwrap().text)
        );
    }
}

#[test]
fn a_local_name_for_a_rate_does_not_hide_other_readings_of_its_factors() {
    for (language, query, pick, expected) in [
        (
            "ca",
            "300 nmi / 50 gal in mi/gal",
            "13:16:1*galileo^1",
            "300 nautical miles ÷ 50 galileos → miles/galileo",
        ),
        (
            "az",
            "3 g in m/s^2",
            "2:3:1*day^1",
            "3 days → minutes/second^2",
        ),
    ] {
        for codes in [["en", language], [language, "en"]] {
            let e = engine(&codes, "en");
            let mut r = request("en");
            let alternate = unitcast::Pick::decode(pick).unwrap();
            let result = e.answer(query, &r);
            assert!(
                result.menus.iter().any(|m| {
                    m.span.start == alternate.start
                        && m.span.end == alternate.end
                        && m.options.iter().any(|o| o.reading == alternate.reading)
                }),
                "{codes:?} {query}: {:?}",
                result.menus
            );
            r.picks.push(alternate);
            let edited = e.answer(query, &r);
            assert_eq!(edited.error, None, "{codes:?}");
            assert_eq!(edited.parsed.unwrap().text, expected);
        }
    }
}

#[test]
fn a_prefix_only_denominator_is_not_a_second_name_for_the_amount() {
    let e = engine(&["hy"], "en");
    let a = e.answer("մեկուկես ժամը քանի րոպե է", &request("en"));
    assert_eq!(a.answers[0].text, "90 min");
    assert!(a.menus.is_empty(), "{:?}", a.menus);
}

#[test]
fn case_and_rate_filters_preserve_other_local_meanings() {
    let r = request("en");
    let e = engine(&["bs"], "bs");
    let value = e.answer("(5 миља у км) / 50305", &request("bs"));
    assert_eq!(value.error, None);
    assert!(value.menus.is_empty());
    for (language, query, keep, omit) in [
        (
            "bs",
            "15 KM za kilo * 300 g",
            "1*BAM^1",
            "1*standard-gravity^1",
        ),
        ("et", "6.5 K/km * 2 km in K", "1*month^1", "1*kilometer^1"),
        (
            "es",
            "$30/h for 30m in USD",
            "1*minute^1",
            "1*nautical-mile^1",
        ),
    ] {
        let value = engine(&["en", language], "en").answer(query, &r);
        let has = |id: &str| {
            value
                .menus
                .iter()
                .flat_map(|m| &m.options)
                .any(|o| o.reading == id)
        };
        assert!(has(keep) && !has(omit), "{language}: {:?}", value.menus);
    }
}

#[test]
fn numbers_and_articles_cannot_replace_a_working_conversion_connector() {
    let r = request("en");
    for (language, text, marker) in [
        ("da", "250 cal to joules", "to"),
        ("nb", "5 km to ft in cm", "to"),
        ("ca", "5 milles a quilòmetres", "a"),
        ("gl", "5 millas a quilómetros", "a"),
        ("gl", "cantos ml ten unha cunca", "ten"),
    ] {
        for pair in [["en", language], [language, "en"]] {
            let answer = engine(&pair, "en").answer(text, &r);
            assert!(answer.parsed.unwrap().text.contains('→'), "{pair:?} {text}");
            assert!(
                answer
                    .menus
                    .iter()
                    .all(|m| m.span.text(text) != Some(marker)),
                "{pair:?} {text}: {:?}",
                answer.menus
            );
        }
    }
    let e = engine(&["en", "ca"], "en");
    assert_eq!(
        e.answer("5 miles a minute", &r).parsed.unwrap().text,
        "5 miles/minute"
    );
    let e = engine(&["en", "da"], "en");
    assert_eq!(
        e.answer("2 days two hours", &r).parsed.unwrap().text,
        "2 days + 2 hours"
    );
}

#[test]
fn repeated_borrowed_symbols_obey_the_same_order_as_native_symbols() {
    for code in ["am", "uk"] {
        for languages in [[code, "en"], ["en", code]] {
            let result = engine(&languages, "en").answer("5 ft 3 in in cm", &request("en"));
            assert_eq!(result.answers[0].text, "160.02 cm");
            assert_eq!(result.menus.len(), 1, "{languages:?}: {:?}", result.menus);
            assert_eq!(result.readings.len(), 1);
            assert!(result.languages.is_empty());
        }
    }
}

#[test]
fn only_open_angles_in_the_chosen_rate_produce_menus() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, expected) in [
        ("sin(30) * 2 h", 1),
        ("asin(1) × 30 min", 0),
        ("asin(1) * 2 h / asin(1)", 0),
    ] {
        let a = e.answer(text, &r);
        assert_eq!(a.error, None, "{text}");
        assert_eq!(
            a.menus
                .iter()
                .filter(|m| m.selected == "1*radian^1")
                .count(),
            expected,
            "{text}"
        );
        assert_eq!(
            a.readings
                .iter()
                .filter(|m| m.reading == "1*radian^1")
                .count(),
            expected,
            "{text}"
        );
    }
}

#[test]
fn an_open_angle_can_be_chosen_before_the_conversion() {
    let r = request("en");
    for code in ["cs", "sk", "sl"] {
        let e = engine(&["en", code], "en");
        for text in ["25 to deg", "pi to rad"] {
            let a = e.answer(text, &r);
            assert_eq!(a.error, None);
            assert_eq!(a.readings[0].reading, "1*radian^1", "{code} {text}");
            assert_eq!(a.readings[0].start, a.readings[0].end);
        }
    }
    let a = engine(&["en", "ca"], "en").answer("$3/kg in eur per 100 g", &r);
    assert_eq!(a.parsed.unwrap().text, "3 USD/kilogram → EUR/100 grams");
    assert_eq!(a.readings[0].reading, "1*USD^1");
}

#[test]
fn the_last_quantity_cancels_a_price_instead_of_repeating_its_prefix() {
    let text = "ദിവസം 900 രൂപ * 26 ദിവസം";
    let a = engine(&["ml"], "en").answer(text, &request("en"));
    assert_eq!(a.parsed.unwrap().text, "900 INR/day × 26 days");
    assert!(a.menus.is_empty(), "{:?}", a.menus);
    assert!(a.readings.is_empty());
}

#[test]
fn a_unit_in_one_language_can_also_scale_a_number_in_another_language() {
    let e = engine(&["az", "en"], "en");
    for query in ["5 mil km", "5 mili kilometrə çevir"] {
        let mut r = request("en");
        let a = e.answer(query, &r);
        assert_eq!(a.parsed.unwrap().text, "5 miles → kilometers");
        assert!(
            a.menus
                .iter()
                .flat_map(|m| &m.options)
                .any(|o| o.reading == "~mil=1000000")
        );
        r.picks
            .push(unitcast::Pick::decode("2:5:~mil=1000000").unwrap());
        assert_eq!(
            e.answer(query, &r).parsed.unwrap().text,
            "5,000,000 kilometers"
        );
    }
    assert_eq!(
        e.answer("5 mil km in ft", &request("en"))
            .parsed
            .unwrap()
            .text,
        "5,000,000 kilometers → feet"
    );
}

#[test]
fn a_side_connector_can_multiply_an_implicit_angle_by_a_unit() {
    let query = "acos(-1) per degree";
    for active in [["ca", "en"], ["en", "ca"]] {
        let e = engine(&active, "en");
        let mut r = request("en");
        let a = e.answer(query, &r);
        assert_eq!(a.parsed.unwrap().text, "acos(−1)/degree");
        assert!(
            a.menus
                .iter()
                .flat_map(|m| &m.options)
                .any(|o| o.reading == "~per=by+for+per")
        );
        r.picks
            .push(unitcast::Pick::decode("9:12:~per=by+for+per").unwrap());
        assert_eq!(
            e.answer(query, &r).parsed.unwrap().text,
            "acos(−1) × 1 degree"
        );
    }
}

#[test]
fn the_same_rate_word_can_join_descending_amounts_in_another_language() {
    for (active, parsed) in [
        (["fil", "en"], "2 weeks + 8 hours"),
        (["en", "fil"], "2 weeks ÷ 8 hours"),
    ] {
        let e = engine(&active, "en");
        let r = request("en");
        let simple = e.answer("2 weeks at 8 hours", &r);
        assert_eq!(simple.parsed.unwrap().text, parsed);
        assert_eq!(simple.menus[0].options.len(), 2);
        assert!(
            simple.menus[0]
                .options
                .iter()
                .any(|o| o.name == "2 weeks + 8 hours")
        );
        let text = "5 talampakan at 3 pulgada sa sentimetro";
        let answer = e.answer(text, &r);
        assert_eq!(answer.answers[0].text, "160.02 cm");
        assert!(
            answer
                .menus
                .iter()
                .any(|menu| menu.options.iter().any(|o| o.reading == "~at=at"))
        );
        let mut restored = r.clone();
        restored
            .picks
            .push(unitcast::Pick::decode("13:15:~at=at").unwrap());
        assert_eq!(e.answer(text, &restored).answers[0].text, "50.8 cm/in");
        let grouped = e.answer("2 weeks at 8 hours/1 day", &r);
        assert_eq!(grouped.parsed.unwrap().text, "(2 weeks + 8 hours) ÷ 1 day");
        assert!(grouped.languages.is_empty());
        let rate = e.answer("100 m at 10 m/s", &r);
        assert_eq!(rate.parsed.unwrap().text, "100 meters ÷ 10 meters/second");
        assert_eq!(rate.menus.len(), 1);
        assert_eq!(rate.readings[0].reading, "1*meter^1");
    }
}

#[test]
fn a_prefix_that_can_also_mean_per_keeps_the_denominator_readings() {
    let e = engine(&["he"], "en");
    for (query, span) in [("1 kg בפאונד", "6:11"), ("קילו אחד בפאונד", "10:15")]
    {
        let mut r = request("en");
        let a = e.answer(query, &r);
        assert_eq!(a.parsed.unwrap().text, "1 kilogram → pounds");
        assert_eq!(a.readings.len(), 1);
        assert_eq!(a.readings[0].reading, "1*pound^1");
        r.picks
            .push(unitcast::Pick::decode(&format!("{span}:1*GBP^1")).unwrap());
        assert_eq!(e.answer(query, &r).parsed.unwrap().text, "1 kilogram/GBP");
    }
    assert!(e.answer("1 kg פאונד", &request("en")).readings.is_empty());
}

#[test]
fn compatible_units_remain_selectable_beside_another_language() {
    for (active, query, reading, wanted) in [
        (
            ["en", "az"],
            "sec in min",
            "1*arcsecond^1",
            "1000 radians → arcseconds",
        ),
        (
            ["az", "en"],
            "sec in min",
            "1*arcsecond^1",
            "1000 radians → arcseconds",
        ),
        (
            ["es", "en"],
            "400 m at 4 min/km",
            "1*minute^1",
            "400 minutes",
        ),
        (
            ["gl", "en"],
            "400 m at 4 min/km",
            "1*minute^1",
            "400 minutes",
        ),
        (
            ["en", "es"],
            "400 m at 4 min/km",
            "1*minute^1",
            "400 minutes",
        ),
        (
            ["en", "gl"],
            "400 m at 4 min/km",
            "1*minute^1",
            "400 minutes",
        ),
        (
            ["it", "en"],
            "5 GB in 10 min in Mbps",
            "1*gibibyte^1",
            "5 gibibytes",
        ),
    ] {
        let e = engine(&active, "en");
        let mut r = request("en");
        let response = e.answer(query, &r);
        let pick = response
            .menus
            .iter()
            .find(|m| m.options.iter().any(|o| o.reading == reading));
        assert!(pick.is_some(), "{active:?} {query} missing {reading}");
        let span = pick.unwrap().span;
        r.picks.push(unitcast::Pick {
            start: span.start,
            end: span.end,
            reading: reading.into(),
            default: false,
        });
        let restored = e.answer(query, &r);
        assert!(!restored.answers.is_empty(), "{active:?} {query}");
        assert!(
            restored.parsed.unwrap().text.contains(wanted),
            "{active:?} {query}"
        );
    }
}

#[test]
fn an_attached_unit_power_cannot_negate_a_quantity_after_a_connector() {
    for languages in [["en", "sl"], ["sl", "en"]] {
        let e = engine(&languages, "en");
        let r = request("en");
        let query = "10 TB in S3 at 0.023 USD/GB";
        assert_eq!(
            e.answer(query, &r).error.map(|e| e.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{languages:?} {query}"
        );
    }
}

#[test]
fn the_albanian_rate_phrase_keeps_its_article_with_the_currency() {
    for active in [&["sq"][..], &["sq", "en"], &["en", "sq"]] {
        let e = engine(active, "en");
        let r = request("sq");
        for (question, equivalent) in [
            ("kursi i dollarit", "1 USD"),
            ("96305 kursi i dollarit", "96305 USD"),
            ("20 përqind e 500 kursi i dollarit", "20% * 500 USD"),
        ] {
            let actual = e.answer(question, &r);
            let expected = e.answer(equivalent, &r);
            assert_eq!(actual.error, None, "{active:?} {question}");
            assert_eq!(
                actual.parsed.unwrap().text,
                expected.parsed.unwrap().text,
                "{active:?} {question}"
            );
            assert_eq!(
                actual.answers[0].text, expected.answers[0].text,
                "{active:?} {question}"
            );
        }
    }
}

#[test]
fn armenian_share_questions_accept_the_sign_with_its_definite_suffix() {
    let e = engine(&["hy"], "en");
    let r = request("hy");
    let expected = e.answer("20 / 80 → %", &r);
    let mut problems = Vec::new();
    for question in [
        "80-ի քանի տոկոսն է 20",
        "80-ի քանի % է 20",
        "80-ի քանի %-ն է 20",
        "80-ի քանի %ն է 20",
        "80-ի քանի՞ տոկոսն է 20",
        "80-ի քանի՞ % է 20",
        "80-ի քանի՞ %-ն է 20",
    ] {
        let answer = e.answer(question, &r);
        if answer.parsed.as_ref().map(|p| &p.text) != expected.parsed.as_ref().map(|p| &p.text)
            || answer.answers.first().map(|a| &a.text) != Some(&expected.answers[0].text)
        {
            problems.push(format!(
                "{question}: {:?} {:?}",
                answer.parsed.map(|p| p.text),
                answer.error
            ));
        }
    }
    assert!(problems.is_empty(), "{}", problems.join("\n"));
}

#[test]
fn a_unit_cannot_mix_a_slash_and_a_shared_conversion_word() {
    let mut errors = Vec::new();
    for line in include_str!("../../data/corpus/per-words.txt")
        .lines()
        .filter(|s| !s.starts_with('#'))
    {
        let mut fields = line.split(" | ");
        let codes = fields.next().unwrap().split(',').collect::<Vec<_>>();
        let text = fields.next().unwrap();
        let expected = fields.next().unwrap();
        let result = engine(&codes, "en").answer(text, &request(codes[0]));
        let actual = result
            .parsed
            .map(|p| p.text)
            .unwrap_or_else(|| result.error.unwrap().reason.code().to_string());
        if actual != expected {
            errors.push(format!("{line} got {actual}"));
        }
    }
    assert!(errors.is_empty(), "{}", errors.join("\n"));
}
