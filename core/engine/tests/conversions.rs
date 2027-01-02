#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::{engine, request_without_buttons as request};

fn check(language: &str, rows: &[(&str, &str)]) {
    let engine = engine(&[language], "en");
    for (text, expected) in rows {
        let result = engine.answer(text, &request(language));
        let answer = result.answers.first().map(|a| a.text.as_str());
        assert_eq!(
            answer,
            Some(*expected),
            "{text}: {:?} {:?}",
            result.parsed.map(|p| p.text),
            result.error
        );
    }
}

#[test]
fn quotients_follow_the_written_order() {
    check("ja", &[("4人で96ユーロ", "0.0417 people/EUR")]);
    check(
        "en",
        &[
            ("4 people for 96 euros", "0.0417 people/EUR"),
            ("96 euros for 4 people", "24.00 EUR/person"),
        ],
    );
}

#[test]
fn a_rate_question_still_supplies_one_unit_in_parentheses() {
    for (code, text, currency) in [
        ("sq", "kursi i dollarit", "CAD"),
        ("he", "שער הדולר", "USD"),
    ] {
        let e = engine(&[code], "en");
        let mut r = request(code);
        if code == "sq" {
            r.locale.region = "CA".into();
            r.local.insert(currency.into());
        }
        let expected = e.answer(&format!("(1 {currency}) / 30880"), &r);
        let grouped = e.answer(&format!("({text}) / 30880"), &r);
        assert_eq!(
            grouped.parsed.unwrap().text,
            expected.parsed.unwrap().text,
            "{text}"
        );
        assert_eq!(grouped.answers[0].text, expected.answers[0].text);
    }
}

#[test]
fn a_destination_particle_closes_a_compound_source() {
    check(
        "ja",
        &[("45/60を%に", "75%"), ("1200 mxn / 3をusdに", "20.14 USD")],
    );
    check(
        "ko",
        &[
            ("45/60를 %로", "75%"),
            ("1200 mxn / 3를 usd로", "20.14 USD"),
        ],
    );
}

#[test]
fn a_unit_with_a_power_accepts_a_destination_particle() {
    check(
        "ko",
        &[
            ("1 ha를 m²로", "10,000 m²"),
            ("1 ha를 m2로", "10,000 m²"),
            ("1 L를 cm³로", "1,000 cm³"),
            ("1 L를 cm3로", "1,000 cm³"),
        ],
    );
}

#[test]
fn dividing_a_distance_by_a_speed_gives_a_duration() {
    for (code, text, expected) in [
        ("en", "1 au / c", "499 s"),
        ("de", "384400 km / c", "1,28 s"),
    ] {
        let result = engine(&[code], "en").answer(text, &request(code));
        let answers = result
            .answers
            .iter()
            .map(|a| a.text.as_str())
            .collect::<Vec<_>>();
        assert!(answers.contains(&expected), "{text}: {answers:?}");
    }
}

#[test]
fn conversion_to_an_inverse_unit_preserves_frequency() {
    check(
        "en",
        &[
            ("60 bpm in 1/s", "1 s⁻¹"),
            ("60 bpm in 1 / s", "1 s⁻¹"),
            ("120 Hz in 1/s", "120 s⁻¹"),
        ],
    );
}

#[test]
fn a_scale_spelling_that_cancels_a_denominator_is_a_unit() {
    check("az", &[("9 L/min * 8 min", "72 L")]);
}

#[test]
fn changing_only_the_numerator_prefers_a_new_unit() {
    check(
        "en",
        &[
            ("$8/kg $", "12.29 AUD/kg"),
            ("8 USD/kg in $", "12.29 AUD/kg"),
            ("8 USD/kg in $/kg", "8.00 USD/kg"),
            ("8 USD in $", "8.00 USD"),
            ("$8/kg in USD", "8.00 USD/kg"),
            ("8 gal/h in gallons", "8 US gal/h"),
            ("15 mg/h in mg", "15 mg/h"),
        ],
    );
}

#[test]
fn rate_direction_and_the_base_of_a_price_survive_rephrasing() {
    check(
        "en",
        &[
            ("10 min every 60 min for 90m", "15 min"),
            ("15 mg per 1 kg at 150 mg", "10 kg"),
            ("15 mg/kg at 150 mg", "10 kg"),
            ("5 people at (100 W + 20 W)", "600 W"),
            ("5 people at 120 watts", "600 W"),
            ("$3 each for 1 kg 500 g", "4.50 USD"),
            ("$3 each for 1 kg + 500 g", "4.50 USD"),
            ("at $3 5 items", "15.00 USD"),
            ("5 items at $3", "15.00 USD"),
        ],
    );
}

#[test]
fn a_proportional_change_preserves_the_base() {
    check(
        "en",
        &[
            ("20% on 5%", "6%"),
            ("1/5 on 5% in %", "6%"),
            ("20% on 0.05 in %", "6%"),
            ("5% + 20%", "25%"),
            ("(20 divided by 4) more than 50", "55"),
            ("(20 / 4) less than 50", "45"),
        ],
    );
}

#[test]
fn fractional_numerals_can_inherit_the_measured_unit() {
    check(
        "en",
        &[
            ("0.5 an hour in minutes", "30 min"),
            (".5 a cup in tbsp", "8 tbsp"),
            ("5ft and 10.5in cm", "179.07 cm"),
            ("1yd and 2.5in cm", "97.79 cm"),
            ("1 hour and 0.5 in minutes", "90 min"),
            ("5 ft and 0.5 in inches", "66 in"),
        ],
    );
}

#[test]
fn decimal_syntax_and_rate_evidence_are_independent() {
    let e = engine(&["en"], "en");
    for format in ["de", "es", "ar", "ko", "ja"] {
        let r = request(format);
        for (text, expected) in [
            ("0.5 an hour in minutes", "30 min"),
            ("zero point five an hour in minutes", "30 min"),
            ("5 ft and 0.5 in inches", "66 in"),
            ("12.50 an hour for 8 hours", "100"),
            ("12.00 an hour for 8 hours", "96"),
        ] {
            let actual = e.answer(text, &r);
            assert_eq!(
                actual.answers.first().map(|a| a.text.as_str()),
                Some(expected),
                "{format} {text}"
            );
        }
    }
}

#[test]
fn a_decimal_with_a_unit_keeps_its_measurement() {
    check(
        "en",
        &[
            ("1 hour and 15.5 minutes in seconds", "4,530 s"),
            ("5 ft and 2.5 inches in cm", "158.75 cm"),
            ("5 ft and 2.5 in", "1.5875 m"),
        ],
    );
    for (language, text) in [
        ("de", "1 Stunde und 15,5 Minuten in Sekunden"),
        ("es", "1 hora y 15,5 minutos en segundos"),
        ("ar", "1 ساعة و 15.5 دقيقة → s"),
        ("ko", "1시간과 15.5분 → s"),
        ("ja", "1時間と15.5分 → s"),
    ] {
        let e = engine(&[language], "en");
        let r = request(language);
        let actual = e.answer(text, &r);
        let expected = e.answer("4530 s → s", &r);
        assert!(!actual.answers.is_empty(), "{language} {text}");
        assert_eq!(
            actual.answers.first().map(|a| &a.text),
            expected.answers.first().map(|a| &a.text),
            "{language} {text}"
        );
    }
}

#[test]
fn a_rate_keeps_its_denominator_in_either_order() {
    check(
        "en",
        &[
            ("8 hours for 12.50 an hour", "100"),
            ("12.50 an hour for 30 minutes per day", "6.25 day⁻¹"),
            ("12.00 an hour for 30 minutes a day", "6 day⁻¹"),
            ("30 minutes a day at 12.50 an hour in 1/day", "6.25 day⁻¹"),
            ("40 hours a week at 12.50 an hour", "500 week⁻¹"),
            ("12.50 an hour for 40 hours a week", "500 week⁻¹"),
            ("12.50 a minute for 40 hours a week", "30,000 week⁻¹"),
            (
                "12.50 a minute for 40 hours a week in 1/week",
                "30,000 week⁻¹",
            ),
            ("12.50 per minute for 40 hours a week", "30,000 week⁻¹"),
            ("1.5 a day for 7 days", "10.5"),
            ("half an hour for 2 hours", "0.25"),
            ("half an hour for 120 minutes", "0.25"),
            ("3 miles for half a mile", "6"),
            ("2 cups for half a cup", "4"),
        ],
    );
    let e = engine(&["en"], "en");
    let r = request("en");
    for (parts, first, last) in [
        (["0.5", "zero point five"].as_slice(), "3.5", "3.5"),
        (&["½", "1/2", "half"], "0.07142857143", "14"),
    ] {
        for part in parts {
            for (text, expected) in [
                (format!("{part} a day for 7 days"), first),
                (format!("7 days for {part} a day"), last),
            ] {
                let result = e.answer(&text, &r);
                assert_eq!(
                    result.answers.first().map(|a| a.text.as_str()),
                    Some(expected),
                    "{text}"
                );
            }
        }
    }
}

#[test]
fn a_fractional_numerator_keeps_its_written_denominator() {
    check(
        "en",
        &[
            ("half an hour a day for a week in minutes", "210 min"),
            ("half a cup a day for a week in ml", "828.06 mL"),
            ("half a mile per day for a week in km", "5.63 km"),
            ("7 days at half a mile a day in km", "5.63 km"),
            ("1/2 a cup a day for 7 days", "3.5 cups"),
        ],
    );
}

#[test]
fn a_rate_pair_binds_before_a_following_adjustment() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for pair in [
        "40 hours a week at 12.50 an hour",
        "12.50 an hour for 40 hours a week",
        "12.50 an hour over 40 hours a week",
        "12.50 an hour * 40 hours a week",
        "40 hours a week × 12.50 an hour",
        "12.50 an hour times 40 hours a week",
    ] {
        for (extension, expected) in [
            ("", "500 week⁻¹"),
            (" - 20%", "400 week⁻¹"),
            (" + 20%", "600 week⁻¹"),
        ] {
            let text = format!("{pair}{extension}");
            let actual = e.answer(&text, &r);
            assert_eq!(
                actual.answers.first().map(|a| a.text.as_str()),
                Some(expected),
                "{text}"
            );
        }
    }
}

#[test]
fn a_fraction_can_supply_the_denominator_of_an_existing_rate() {
    check(
        "en",
        &[
            ("40 hours a week for half a week in hours", "20 h"),
            ("half a week for 40 hours a week in hours", "20 h"),
            ("15 mg/kg for half a kg in mg", "7.5 mg"),
            ("12.50 an hour for half a day", "150"),
            ("half a day for 12.50 an hour", "150"),
            ("12.00 an hour for half a day", "144"),
        ],
    );
}

#[test]
fn ratios_and_explicit_divisors_keep_fractional_measurements() {
    check(
        "en",
        &[
            ("half an hour out of 8 hours", "0.0625"),
            ("1 hour out of half a day", "0.08333333333"),
            ("half a gram per 100 grams in %", "0.5%"),
            ("half an hour every 2 hours in %", "25%"),
        ],
    );
}

#[test]
fn an_article_needs_a_distributive_partner_to_infer_a_rate() {
    check(
        "en",
        &[
            ("12.50 an hour for 30m", "6.25"),
            ("30m at 12.50 an hour", "6.25"),
            ("12.50 an hour for 0.5 a day", "150"),
            ("half a foot times 6 inches", "36 in²"),
            ("15 minutes in half an hour as a percentage", "50%"),
            ("half an hour in 8 hours as a percentage", "6.25%"),
            ("12.00 an hour per 2 people in 1/h/person", "6 h⁻¹·person⁻¹"),
        ],
    );
}

#[test]
fn a_direct_target_identifies_the_supplied_measure_in_either_order() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (measure, rate, target, expected) in [
        ("half a gram", "15 g/kg", "mg", "7.5 mg"),
        ("half a minute", "10 minutes per hour", "seconds", "5 s"),
        ("0.5 a week", "8 hours a day", "hours", "28 h"),
        ("1/2 a week", "8 hours a day", "hours", "28 h"),
    ] {
        for (a, b) in [(measure, rate), (rate, measure)] {
            let text = format!("{a} * {b} in {target}");
            assert_eq!(e.answer(&text, &r).answers[0].text, expected, "{text}");
        }
    }
}

#[test]
fn a_rate_application_identifies_the_multiplier_by_its_role() {
    check(
        "en",
        &[
            ("0.5 a day at 12.50 an hour", "150"),
            ("at 12.50 an hour 0.5 a day", "150"),
            ("0.5 an hour at 2.50 a minute", "75"),
            ("40 hours a week for 0.5 a week", "20 h"),
            ("12.50 an hour in 8 hours", "100"),
            ("half an hour over 8 hours as a percentage", "6.25%"),
            ("15 minutes over half an hour in %", "50%"),
            ("15 minutes over 0.5 an hour in %", "50%"),
            ("(15 minutes over 0.5 an hour) in %", "50%"),
            ("(15 minutes over 0.5 an hour) * 100", "50"),
            ("(0.5 an hour over 8 hours) in %", "6.25%"),
            ("10 minutes per hour for half a minute in seconds", "180 s"),
            ("15 g/kg for half a gram in grams", "33.33 g"),
        ],
    );
}

#[test]
fn a_measured_factor_can_supply_either_side_of_a_stated_rate() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (measure, rate, target, expected) in [
        ("half an hour", "5 min/km", " in km", "6 km"),
        ("0.5 a mile", "6 mph", " in minutes", "5 min"),
        ("half a gigabyte", "10 MB/s", " in seconds", "50 s"),
    ] {
        for (a, b) in [(measure, rate), (rate, measure)] {
            let text = format!("{a} for {b}{target}");
            assert_eq!(e.answer(&text, &r).answers[0].text, expected, "{text}");
        }
    }
    for (measure, rate, expected) in [
        ("0.5 a week", "8 hours a day", "1.17 days"),
        ("0.5 a pound", "15 mg/kg", "3.4 mg"),
    ] {
        for text in [
            format!("{rate} for {measure}"),
            format!("{rate} * {measure}"),
            format!("{measure} * {rate}"),
        ] {
            assert_eq!(e.answer(&text, &r).answers[0].text, expected, "{text}");
        }
    }
}

/// Of two equal words the first is the unit of a number that needs one. After an
/// exponent, a divisor or a factor the amount is complete, so it converts.
#[test]
fn a_repeated_word_converts_a_complete_amount() {
    for codes in [&["en"][..], &["en", "es"], &["am", "en"]] {
        let reader = engine(codes, "en");
        for (query, expected) in [
            ("100 cm^2 in in^2", "15.5 in²"),
            ("1 m3 in in3", "61,023.74 in³"),
            ("9.8 m/s^2 in in/s^2", "385.83 in/s²"),
            ("10 ft / 2 in in", "60 in"),
            ("72 in / 3 in in", "24 in"),
            ("30 cm * 3 in in", "35.43 in"),
            ("5 ft 2 in in in", "62 in"),
            ("24 / 2 in in in", "0.0833 in"),
        ] {
            let answer = reader.answer(query, &request("en"));
            let text = answer.answers.first().map(|a| a.text.as_str());
            assert_eq!(text, Some(expected), "{codes:?} {query}");
        }
    }
}

/// In `100 g W minute W hour` the word W first divides and then multiplies. Two
/// units with a word between them also ask for a count, but only alone.
#[test]
fn a_repeated_word_gives_a_rate_and_then_its_duration() {
    for (code, query) in [
        ("es", "100 g por minuto por hora"),
        ("bg", "100 г за минута за час"),
        ("vi", "100 g cho phút cho giờ"),
    ] {
        let answer = engine(&[code], "en").answer(query, &request("en"));
        let line = answer.parsed.map(|parsed| parsed.text);
        let expected = "100 grams/minute × 1 hour";
        assert_eq!(line.as_deref(), Some(expected), "{code} {query}");
    }
}

/// A target ends a query. Chains, groups and arguments cannot contain one.
#[test]
fn a_target_has_no_place_inside_an_expression() {
    for (code, query) in [
        ("en", "1 L in gallons in pints"),
        ("en", "5 USD in EUR JPY"),
        ("de", "(5 USD in EUR) * 3"),
        ("es", "round(10 km en millas)"),
        ("ko", "(1시간 30분은 몇 분) / 2"),
    ] {
        let answer = engine(&[code], code).answer(query, &request(code));
        let reason = answer.error.map(|error| error.reason);
        assert_eq!(reason, Some(unitcast::Reason::Syntax), "{code} {query}");
    }
}
