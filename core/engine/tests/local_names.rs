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
        assert_eq!(result.answers[0].text, "2,790 arcmin");
        if languages[0] == "af" {
            assert_eq!(e.answer("5 min 3", &r).answers[0].number, "2");
        }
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
fn a_contested_connector_teaches_the_language_only_when_it_corrects_a_failed_reading() {
    // The spelling of the conversion word is also a Slovenian conjunction.
    let r = request("en");
    let e = engine(&["sl", "en"], "en");
    let first = engine(&["en", "sl"], "en");
    for text in [
        "0 K in F",
        "€49.99 in USD",
        "8 oz + 1 lb in oz",
        "1 troy oz in g",
        "how much is 100 eur in usd",
        "tell me 70 F in C",
        "what's 5 usd in eur",
    ] {
        let result = e.answer(text, &r);
        assert_eq!(result.error, None, "{text}");
        assert_eq!(result.languages, ["en"], "{text}");
        assert!(first.answer(text, &r).languages.is_empty(), "{text}");
    }
    // The connector overlaps an entire compound spelling in both languages.
    for text in [
        "1 oz in g",
        "5 kg/s in lb/min",
        "-40 N in lbf",
        "100 Nm in lb-ft",
    ] {
        assert!(e.answer(text, &r).languages.is_empty(), "{text}");
    }
    // A word that can only be omitted does not compete with a conversion.
    for text in ["1,500 m to km", "convert 72 f to c please"] {
        assert!(e.answer(text, &r).languages.is_empty(), "{text}");
    }
    // The function name is also a local currency spelling. It gives the
    // conjunction priority until the conversion forces the second reading.
    assert_eq!(
        first.answer("sum(1 h, 30 min, 900 s) in min", &r).languages,
        ["en", "sl"]
    );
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
fn a_list_corrects_a_conjunction_that_would_drop_its_last_unit() {
    let e = engine(&["sl", "en"], "en");
    let first = engine(&["en", "sl"], "en");
    let r = request("en");
    for text in [
        "176 cm ft+in",
        "176 cm ft in",
        "176 cm to ft, in",
        "176 cm to ft+in",
    ] {
        let result = e.answer(text, &r);
        assert_eq!(
            result.parsed.unwrap().text,
            "176 centimeters → feet + inches",
            "{text}"
        );
        assert_eq!(result.languages, ["en"], "{text}");
        assert!(first.answer(text, &r).languages.is_empty(), "{text}");
    }
    for (text, languages) in [("176 cm to ft in", vec![]), ("176 cm in ft in", vec!["en"])] {
        let result = e.answer(text, &r);
        assert_eq!(
            result.parsed.unwrap().text,
            "176 centimeters → feet → inches",
            "{text}"
        );
        assert_eq!(result.languages, languages, "{text}");
    }
    assert!(e.answer("176 cm to in+ft", &r).languages.is_empty());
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
        assert_eq!(result.languages, ["en"], "{text}");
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
    assert_eq!(e.answer("9:15 to 17:45 in h", &r).languages, ["en"]);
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
    assert_eq!(answer.languages, ["fil"]);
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
