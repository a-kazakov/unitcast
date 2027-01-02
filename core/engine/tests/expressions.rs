#![forbid(unsafe_code)]
mod support;
use support::{engine, request};

fn answers(rows: &[(&str, &str, &str)]) {
    let mut failures = Vec::new();
    for &(language, query, expected) in rows {
        let response = engine(&[language], "en").answer(query, &request("en"));
        let answer = response.answers.first().map(|a| a.text.as_str());
        if answer != Some(expected) {
            let parsed = response.parsed.map(|p| p.text);
            failures.push(format!(
                "{language} {query} => {parsed:?} {answer:?} {:?}, wanted {expected}",
                response.error
            ));
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn source_and_target_without_an_amount_convert_one() {
    answers(&[
        ("en", "from euros to yen", "173.59 JPY"),
        ("es", "de euros a yenes", "173.59 JPY"),
    ]);
}

#[test]
fn local_radix_names_work_as_targets() {
    answers(&[
        ("de", "255 in hex", "ff"),
        ("ja", "255を16進数に", "ff"),
        ("ko", "255를 16진수로", "ff"),
    ]);
}

#[test]
fn a_price_can_precede_or_follow_its_unit() {
    answers(&[
        ("ja", "時給1200円で6時間", "7,200.00 JPY"),
        ("ja", "1日800バーツで5日", "4,000.00 THB"),
        ("ko", "하루 800바트 5일", "4,000.00 THB"),
        ("es", "300 g a 12 € el kilo", "3.60 EUR"),
    ]);
}

#[test]
fn a_function_can_follow_its_arguments() {
    answers(&[
        ("ko", "7, 8, 12의 평균", "9"),
        ("ja", "7, 8, 12の平均", "9"),
    ]);
}

#[test]
fn a_distributive_suffix_takes_its_base_from_the_partner() {
    let app = engine(&["en"], "en");
    for query in [
        "5 users each at $3/month",
        "$30/hour for 8 hours each",
        "8 hours each for $30/hour",
    ] {
        assert_eq!(
            app.answer(query, &request("en"))
                .error
                .map(|error| error.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{query}"
        );
    }
    answers(&[
        ("en", "5 users at $3/month each", "15.00 USD/mo"),
        ("en", "5 kg at $3 each", "15.00 USD"),
        ("en", "$3 each for 5 kg", "15.00 USD"),
    ]);
}

#[test]
fn a_calculated_part_can_be_negative_or_span_a_long_group() {
    answers(&[
        ("en", "(40-60) of 80 in %", "−25%"),
        ("en", "(30 + 10 + 5 - 25) of 80 in %", "25%"),
    ]);
}

#[test]
fn a_sum_of_adjacent_amounts_requires_descending_units_in_their_preferred_case() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for query in ["1 TB 5 TiB", "1013.25 mbar 1 atm", "10 mm 917 in"] {
        assert_eq!(
            e.answer(query, &r).error.map(|error| error.reason),
            Some(unitcast::Reason::MissingOperator),
            "{query}"
        );
    }
}

#[test]
fn the_name_of_a_calendar_period_is_not_a_choice_of_quantity() {
    let response = engine(&["en"], "en").answer("weeks in the year 2028", &request("en"));
    assert_eq!(
        response.parsed.map(|line| line.text).as_deref(),
        Some("January 1, 2029 − January 1, 2028 → weeks")
    );
    assert!(response.menus.is_empty());
    assert!(response.readings.is_empty());
}

#[test]
fn an_article_before_a_fraction_can_divide_an_existing_amount() {
    let parser = engine(&["af"], "en");
    for (query, expected) in [
        ("'n halwe kilo in gram", "(1 ÷ 2) kilograms → grams"),
        (
            "55607 'n halwe kilo in gram",
            "55,607 ÷ (1 ÷ 2) kilograms → grams",
        ),
    ] {
        let line = parser.answer(query, &request("en")).parsed;
        assert_eq!(line.map(|p| p.text).as_deref(), Some(expected), "{query}");
    }
}

#[test]
fn the_surrounding_expression_selects_the_unit() {
    for (query, expected) in [
        ("30m at 100W", "30 minutes × 100 watts"),
        ("$30/h for 30m", "30 USD/hour × 30 minutes"),
        ("min in 900 decimal", "900 radians → arcminutes → base 10"),
    ] {
        let line = engine(&["en"], "en").answer(query, &request("en")).parsed;
        assert_eq!(line.map(|p| p.text).as_deref(), Some(expected), "{query}");
    }
}

#[test]
fn a_long_measured_quantity_keeps_its_possible_units_in_a_product() {
    let query = "52w1d5h49m12s / (1 TB - 250 GB) at 500 Mbps";
    let line = engine(&["en"], "en").answer(query, &request("en")).parsed;
    assert_eq!(
        line.map(|p| p.text).as_deref(),
        Some(
            "(52 weeks + 1 day + 5 hours + 49 minutes + 12 seconds) ÷ (1 terabyte − 250 gigabytes) × 500 megabits/second"
        )
    );
}

#[test]
fn a_connector_can_belong_to_the_unit_before_it() {
    let line = engine(&["en"], "en")
        .answer("8 oz in eV", &request("en"))
        .parsed;
    assert_eq!(
        line.map(|p| p.text).as_deref(),
        Some("8 ounce-inches → electronvolts")
    );
}

#[test]
fn dropping_a_question_must_still_answer_the_requested_conversion() {
    let response =
        engine(&["de"], "en").answer("3714 wie viele Gramm in einer Unze", &request("en"));
    assert!(response.error.is_some());
}

#[test]
fn a_written_number_multiplies_the_count_of_a_named_unit() {
    let line = engine(&["bs"], "en")
        .answer("16791 pola sata u sekundama", &request("en"))
        .parsed;
    assert_eq!(
        line.map(|p| p.text).as_deref(),
        Some("8395.5 hours → seconds")
    );
}

#[test]
fn implicit_conversion_preserves_the_price_and_its_duration() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let result = e.answer("$30/h for 30m", &r);
    assert_eq!(result.menus.len(), 2);
    assert_eq!(result.buttons.unwrap().len(), 5);
    for (target, expected) in [("USD", "15.00 USD"), ("EUR", "14.06 EUR")] {
        let response = e.answer(&format!("$30/h for 30m {target}"), &r);
        assert_eq!(response.answers.first().unwrap().text, expected);
    }
}

#[test]
fn a_final_unit_can_convert_a_result_that_cannot_be_split() {
    for (query, line) in [
        ("5 USD in EUR JPY", "5 USD → EUR → JPY"),
        (
            "5 °C in °F K",
            "5 degrees Celsius → degrees Fahrenheit → kelvins",
        ),
    ] {
        let answer = engine(&["en"], "en").answer(query, &request("en"));
        assert_eq!(
            answer.parsed.as_ref().map(|p| p.text.as_str()),
            Some(line),
            "{query}"
        );
    }
}

#[test]
fn a_reciprocal_outranks_an_inferred_numerator() {
    let app = engine(&["en"], "en");
    for (text, expected) in [
        ("1000 an hour in minutes", "1000/hour → minutes"),
        ("1000 an hour in arcminutes", "1000/hour → arcminutes/hour"),
        ("1000 per second in seconds", "1000/second → seconds"),
    ] {
        let answer = app.answer(text, &request("en"));
        assert_eq!(answer.answers.len(), 1, "{text}");
        assert_eq!(
            answer.parsed.as_ref().map(|p| p.text.as_str()),
            Some(expected),
            "{text}"
        );
    }
}

#[test]
fn every_divides_an_amount_but_descending_units_add() {
    let app = engine(&["en"], "en");
    for (text, expected) in [
        ("12 items every 5 minutes", "12 items ÷ 5 minutes"),
        ("12 items every 5 pounds", "12 items ÷ 5 pounds"),
        ("5 ft 3 in 1 cm", "5 feet + 3 inches + 1 centimeter"),
        ("5 ft 3 in 1 yard", "(5 feet + 3 inches) ÷ 1 yard"),
    ] {
        let answer = app.answer(text, &request("en"));
        assert_eq!(
            answer.parsed.as_ref().map(|p| p.text.as_str()),
            Some(expected),
            "{text}"
        );
    }
}

#[test]
fn a_scale_after_a_half_multiplies_only_the_last_group() {
    answers(&[
        ("vi", "trăm rưỡi nghìn", "150,000"),
        ("vi", "1 triệu hai trăm rưỡi nghìn", "1,250,000"),
        ("vi", "4054 trăm rưỡi nghìn", "405,450,000"),
        ("vi", "82038 trăm rưỡi nghìn", "8,203,850,000"),
    ]);
}

#[test]
fn a_rate_name_that_includes_one_still_divides_a_preceding_amount() {
    for (language, query, expected) in [
        ("hi", "36443 एक घंटे में कितने मिनट", "36,443/घंटा → मिनट"),
        ("ur", "40199 ایک گھنٹے میں کتنے منٹ", "40,199/گھنٹہ ← منٹ"),
    ] {
        let response = engine(&[language], language).answer(query, &request("en"));
        assert_eq!(
            response.parsed.as_ref().map(|p| p.text.as_str()),
            Some(expected),
            "{query}"
        );
    }
}

#[test]
fn parentheses_distinguish_a_function_from_a_currency_prefix() {
    use unitcast::Reason::{IncompatibleUnits, MissingOperator};
    let app = engine(&["en"], "en");
    let settings = request("en");
    assert_eq!(
        app.answer("Sh(1)", &settings).parsed.unwrap().text,
        "sinh(1)"
    );
    for (query, expected) in [
        ("sh(1) in sh(1)", MissingOperator),
        ("2 hours + 30 minutes * Sh 100", IncompatibleUnits),
    ] {
        assert_eq!(
            app.answer(query, &settings).error.map(|error| error.reason),
            Some(expected),
            "{query}"
        );
    }
}

#[test]
fn a_partial_target_retains_only_an_uncancelled_divisor() {
    let app = engine(&["en"], "en");
    let context = request("en");
    for query in [
        "1 h/h in seconds",
        "1h30m an hour in seconds",
        "25 millimeters / 200 millimeters in in",
        "25 millimeters / 200 millimeters in inches",
    ] {
        assert_eq!(
            app.answer(query, &context).error.map(|e| e.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{query}"
        );
    }
    for query in ["25 mm / 200 mm in in", "25 mm / 200 mm in inches"] {
        assert_eq!(
            app.answer(query, &context).parsed.unwrap().text,
            "25 millimeters ÷ 200,000,000 → inches"
        );
    }
    let answer = app.answer("1 h 30 min/day in seconds", &context);
    assert_eq!(
        answer.parsed.unwrap().text,
        "(1 hour + 30 minutes)/day → seconds/day"
    );
}

#[test]
fn differently_cased_prefixes_preserve_a_written_rate() {
    let a = engine(&["en"], "en").answer("25 mm / 200 Mm in inches", &request("en"));
    assert_eq!(
        a.parsed.unwrap().text,
        "25 millimeters ÷ 200 megameters → inches/megameter"
    );
}

#[test]
fn a_word_for_an_extra_half_extends_the_preceding_number() {
    answers(&[
        ("ky", "3 жарым кило канча грамм", "3,500 g"),
        ("mn", "3 хагас цаг хэдэн секунд вэ", "12,600 s"),
        ("az", "3 yarım saat neçə dəqiqə", "210 min"),
        ("uz", "3 yarim soat necha daqiqa", "210 min"),
        ("ky", "жарым кило канча грамм", "500 g"),
    ]);
}

#[test]
fn a_discount_with_its_own_base_is_one_operand_of_a_sum() {
    answers(&[
        ("es", "5 + descuento 20% en 80", "69"),
        ("es", "5 + 20% de descuento en 80", "69"),
        ("es", "5 + descuento 20% de 80 + 1", "70"),
        ("es", "5 + descuento 20%", "9"),
        ("es", "5 - descuento 20%", "4"),
        ("en", "5 + 20% off of 80", "69"),
        ("cs", "5 + 20% sleva na 80", "69"),
    ]);
    // A discount phrase can end in a word that also introduces a rate.
    // Adding a number to the discounted price still needs matching units.
    for (language, query) in [
        ("cs", "105 + 20% sleva na 800 Kč"),
        ("bs", "82054 + 20% popusta na 80 KM"),
        ("hr", "71175 + 20% popusta na 80 €"),
        ("sr", "28913 + 20% попуста на 800 динара"),
    ] {
        let answer = engine(&[language], "en").answer(query, &request(language));
        assert_eq!(
            answer.error.map(|error| error.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{query}: {:?}",
            answer.parsed
        );
    }
}

#[test]
fn a_comma_after_a_conversion_can_start_the_next_argument() {
    let app = engine(&["en"], "en");
    let first = app.answer("average asin 0 and 2", &request("en"));
    let text = first.parsed.unwrap().text;
    let second = app.answer(&text, &request("en"));
    assert_eq!(first.answers[0].text, "1");
    assert_eq!(second.answers, first.answers, "{text}");
}

#[test]
fn a_price_per_count_is_complete_before_the_next_multiplier() {
    answers(&[
        (
            "en",
            "1000 tokens at $3 per million tokens * 2",
            "0.006 USD",
        ),
        ("en", "1000 tokens at $3 / 1000000 tokens * 2", "0.006 USD"),
        (
            "en",
            "1000 tokens at $3 per million tokens * $20",
            "0.06 USD²",
        ),
    ]);
}

#[test]
fn a_prefixed_signed_amount_can_be_a_divisor() {
    answers(&[
        ("en", "2026 / $-5", "−405.2 USD⁻¹"),
        ("en", "MMXXVI / $-5", "−405.2 USD⁻¹"),
    ]);
}

#[test]
fn power_targets_and_ambiguous_amounts_follow_the_complete_rate() {
    answers(&[
        ("en", "1 acre each in square meters", "4,046.86 m²"),
        ("en", "3 people for 2 m² each in square feet", "64.58 ft²"),
        ("en", "1 g every 2 kg for 100 lb", "22.68 g"),
        ("en", "1 min every 5 min for 30 min", "6 min"),
    ]);
}

#[test]
fn grouped_notation_changes_retain_the_amount() {
    answers(&[
        ("en", "(2.5 as a fraction) / 2", "1.25"),
        ("en", "(2026 in roman) / 2", "1,013"),
    ]);
}

#[test]
fn a_percentage_question_accepts_the_sign_or_the_word() {
    answers(&[
        ("en", "120 is what % of 150", "80%"),
        ("en", "30 is what % of 200", "15%"),
        ("en", "what % of 150 is 120", "80%"),
        ("en", "what % of 2 is 1/2 + 1/2", "50%"),
        ("en", "what % of 2 is 1/2", "25%"),
        ("en", "what percent of 2 is ½", "25%"),
        ("en", "what % of 2 1/2 is 1/2", "20%"),
        ("en", "what % is 30 of 200", "15%"),
        ("en", "120 as % of 150", "80%"),
        ("en", "120 as a percentage of 150", "80%"),
        ("en", "120 as percent of 150", "80%"),
        ("en", "120% of 150", "180"),
    ]);
}

#[test]
fn a_conversion_cannot_supply_a_missing_percentage_question() {
    let reader = engine(&["en"], "en");
    for query in ["20 is % of 80", "20 is % of 80 in percent"] {
        let response = reader.answer(query, &request("en"));
        assert_eq!(
            response.error.map(|error| error.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{query}: {:?}",
            response.parsed
        );
    }
}

#[test]
fn units_after_numbers_take_precedence_over_bare_functions() {
    let reader = engine(&["en"], "en");
    for query in ["180 lb - 10", "5 lb + 5", "10 sec - 4", "180 kg - 10"] {
        let response = reader.answer(query, &request("en"));
        assert_eq!(
            response.error.map(|error| error.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{query}: {:?}",
            response.parsed
        );
    }
    answers(&[("en", "5 lb(8)", "15"), ("en", "10 sec(0)", "10")]);
}

#[test]
fn a_slash_keeps_a_function_name_in_the_denominator() {
    let reader = engine(&["en"], "en");
    let r = request("en");
    for (query, expected) in [
        ("$3.50/lb - 10%", "3.15 USD/lb"),
        ("$12/lb + 8%", "12.96 USD/lb"),
        ("20 mb/sec - 10%", "18 MB/s"),
        ("100 m/sec + 10%", "110 m/s"),
        ("60 rev/sec - 10%", "54 rev/s"),
        ("30 kg/lb - 2", "29.09 kg/lb"),
        ("lb(8)", "3"),
        ("tg 45 deg", "1"),
        ("sin -30 deg", "−0.5"),
        ("trunc -2.7", "−2"),
        ("ceiling + 3 * 4", "12"),
    ] {
        let result = reader.answer(query, &r);
        assert_eq!(
            result.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}: {:?}",
            result.parsed
        );
    }
    for (query, reason) in [
        ("5 kg at $2/lb + 10", unitcast::Reason::IncompatibleUnits),
        ("$12/lb 5", unitcast::Reason::MissingOperator),
    ] {
        let result = reader.answer(query, &r);
        assert_eq!(result.error.map(|e| e.reason), Some(reason), "{query}");
    }
}

#[test]
fn a_rate_marker_can_also_mean_multiplication() {
    answers(&[("es", "5 € por lb + 10%", "5.50 EUR/lb")]);
    for languages in [["en", "it"], ["it", "en"]] {
        let reader = engine(&languages, "en");
        let r = request("en");
        for (text, expected) in [
            ("$12 per lb + 8%", "12.96 USD/lb"),
            ("100 m per sec + 10%", "110 m/s"),
        ] {
            let answer = reader.answer(text, &r);
            assert_eq!(
                answer.answers.first().map(|a| a.text.as_str()),
                Some(expected),
                "{languages:?} {text}"
            );
        }
        assert!(reader.answer("$12 per lb 5", &r).error.is_some());
    }
}

#[test]
fn conversions_keep_units_whose_names_also_call_functions() {
    answers(&[
        ("en", "10000 s in h+min+sec", "2 h 46 min 40 s"),
        ("en", "75 kg to st+lb+oz", "11 st 11 lb 5.55 oz"),
    ]);
    // A conversion word in one language can be a number in another.
    for languages in [["en", "da"], ["da", "en"]] {
        let reader = engine(&languages, "en");
        for (query, expected) in [("lb to kg", "0.45 kg"), ("min to sec", "60 s")] {
            let answer = reader.answer(query, &request("en"));
            assert_eq!(
                answer.answers.first().map(|a| a.text.as_str()),
                Some(expected),
                "{languages:?} {query}"
            );
        }
    }
}

#[test]
fn a_function_can_open_an_operand_even_when_its_name_also_denotes_a_unit() {
    answers(&[
        ("ms", "tan 45 deg", "1"),
        ("ro", "cot 45 deg", "1"),
        ("rm", "tg 45 deg", "1"),
        ("en", "sec 60 deg", "2"),
        ("en", "sec pi", "−1"),
        ("en", "sec acos(0.5)", "2"),
        ("en", "lb 8", "3"),
        ("en", "1 + sec 60 deg", "3"),
        ("en", "2 * lb 8", "6"),
        ("en", "(lb 8) - 1", "2"),
        ("en", "seven times eight minus six of lb 8", "38"),
    ]);
    let r = request("en");
    // The same letters name a tablespoon in Romansh.
    let both = engine(&["en", "rm"], "en");
    assert_eq!(both.answer("tg 45 deg", &r).answers[0].text, "1");
    assert_eq!(
        both.answer("tg (45 deg)", &r).answers.first().unwrap().text,
        "1"
    );
}

#[test]
fn long_sequences_of_unit_symbols_have_a_bound() {
    let reader = engine(&["en"], "en");
    for query in ["° ".repeat(900), "pm ".repeat(900), "kg cm ".repeat(400)] {
        let response = reader.answer(&query, &request("en"));
        assert_eq!(
            response.error.map(|error| error.reason),
            Some(unitcast::Reason::TooComplex)
        );
    }
}

#[test]
fn a_connector_reading_is_labeled_with_its_target() {
    let reader = engine(&["sl", "en"], "en");
    for text in ["6.5 K/km * 2 km in K", "62 in - 158 cm in mm"] {
        let result = reader.answer(text, &request("en"));
        assert!(result.error.is_none(), "{text}");
        assert!(
            result
                .answers
                .iter()
                .all(|answer| !answer.label.contains('='))
        );
        assert!(
            result
                .menus
                .iter()
                .flat_map(|menu| &menu.options)
                .all(|option| !option.name.contains('='))
        );
    }
    let result = reader.answer("6.5 K/km * 2 km in K", &request("en"));
    assert!(
        result
            .answers
            .iter()
            .any(|a| a.label == "13 km (kilometers)")
    );
}

#[test]
fn a_length_pick_survives_the_prefix_on_a_written_count() {
    let mut input = request("zu");
    input
        .picks
        .push(unitcast::Pick::decode("0:8:1*year-366^1").unwrap());
    for (language, expected) in [("en", "1,830 days"), ("zu", "1,830 izinsuku")] {
        let result = engine(&["zu"], language).answer("iminyaka emi-5 ngezinsuku", &input);
        assert_eq!(
            result.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{language}"
        );
    }
}

#[test]
fn an_exponent_attached_to_a_unit_precedes_a_competing_word() {
    let reader = engine(&["en"], "en");
    let r = request("en");
    for (text, expected) in [
        ("30 psi * 6 in2 / lbf", "180"),
        ("5 kg / 6 in2 / m", "32.81 kg/in"),
        ("5 kg * 2 in2 / mi", "157.83 mg·in"),
        ("5 kg / 6 in3 / m", "32.81 kg/in²"),
        ("30 psi * 6 in2 in lbf", "180 lbf"),
    ] {
        let written = text.replace("in2", "in^2").replace("in3", "in^3");
        let explicit = reader.answer(&written, &r);
        let actual = reader.answer(text, &r);
        assert_eq!(
            actual.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{text}"
        );
        assert_eq!(actual.answers, explicit.answers, "{text}");
        assert_eq!(
            actual.parsed.unwrap().text,
            explicit.parsed.unwrap().text,
            "{text}"
        );
    }
    let duration = reader.answer("5 kg / 6 in2h", &r);
    assert_eq!(duration.parsed.unwrap().text, "5 kilograms ÷ 6 ÷ 2 hours");
}

#[test]
fn complete_answers_for_long_arithmetic_fit_a_phone_stack() {
    let engine = engine(&["en", "ko", "de"], "en");
    let request = request("en");
    std::thread::Builder::new()
        .stack_size(524_288)
        .spawn(move || {
            for (operator, printed, expected) in [
                (" + ", " + ", "500"),
                (" * ", " × ", "1"),
                (" / ", " ÷ ", "1"),
            ] {
                let query = vec!["1"; 500].join(operator);
                let answer = engine.answer(&query, &request);
                assert_eq!(
                    answer.answers.first().map(|a| a.text.as_str()),
                    Some(expected)
                );
                assert_eq!(answer.parsed.unwrap().text, vec!["1"; 500].join(printed));
            }
        })
        .unwrap()
        .join()
        .unwrap();
}

#[test]
fn a_denominator_cannot_negate_the_next_amount() {
    for language in ["sl", "hr", "bs", "sr"] {
        let reader = engine(&[language], "en");
        let r = request(language);
        let adjacent = reader.answer("5 m/s 30", &r);
        assert!(
            adjacent.error.is_some(),
            "{language}: {:?}",
            adjacent.parsed
        );
        let discount = reader.answer("5 m/s - 10%", &r);
        assert_eq!(
            discount.answers[0].text.replace(',', "."),
            "4.5 m/s",
            "{language}"
        );
    }
}

#[test]
fn a_price_denominator_cannot_supply_a_second_amount() {
    let app = engine(&["en"], "en");
    for query in ["5 kg at $3/L 5", "5 kg at $3 / L 5", "5 kg at $3/kg 5"] {
        let response = app.answer(query, &request("en"));
        assert!(response.error.is_some(), "{query} {:?}", response.parsed);
    }
    answers(&[
        ("en", "5 kg at $3/kg", "15.00 USD"),
        ("en", "5 kg at $3 / 5 kg", "3.00 USD"),
    ]);
}

#[test]
fn a_quotient_of_two_lengths_can_supply_a_number_of_radians() {
    // A unit attached to a group measures that group in the written unit.
    answers(&[
        ("en", "(1 m / 2 m) degrees", "30′"),
        ("en", "1 cm/m degrees", "0.57°"),
        ("en", "1 cm/m + 10% degrees", "0.63°"),
        ("en", "1 cm/m + 10% in degrees", "0.63°"),
        ("en", "1 cm/m + 2 cm/m degrees", "1.72°"),
    ]);
    let reader = support::engine(&["en"], "en");
    let r = support::request("en");
    for (q, expected) in [
        ("1 cm / 1 m degrees", "0.57°"),
        ("1 cm / 1 m in degrees", "0.57°"),
        ("1 rad + (1 m / 2 m)", "1.5 rad"),
        ("1 m / 2 m + 1 rad", "1.5 rad"),
    ] {
        let a = reader.answer(q, &r);
        assert_eq!(
            a.answers.first().map(|v| v.text.as_str()),
            Some(expected),
            "{q}: {:?}",
            a.error
        );
        let text = a.parsed.map(|p| p.text).unwrap_or_default();
        assert!(text.contains("radians"), "{q}: {text}");
        assert_eq!(
            reader
                .answer(&text, &r)
                .answers
                .first()
                .map(|v| v.text.as_str()),
            Some(expected),
            "{text}"
        );
    }
}

#[test]
fn explicit_targets_disambiguate_multiplication_and_sides() {
    answers(&[
        ("de", "4 mal 5 Meter in cm²", "200,000 cm²"),
        ("es", "4 por 5 metros en cm²", "200,000 cm²"),
        ("ar", "4 في 5 متر إلى cm²", "200,000 cm²"),
        ("ko", "4 곱하기 5 미터를 cm²로", "200,000 cm²"),
        ("ja", "4かける5メートルをcm²に", "200,000 cm²"),
    ]);
}

#[test]
fn an_explicit_target_prefers_a_direct_product_to_a_reciprocal() {
    answers(&[
        ("es", "3 por 2 kg en gramos", "6,000 g"),
        ("es", "3 por 2 horas en minutos", "360 min"),
        ("pt", "3 por 2 kg em gramas", "6,000 g"),
        ("it", "3 per 2 kg in grammi", "6,000 g"),
        ("it", "3 per 2 kg in kg²", "6 kg²"),
    ]);
}

#[test]
fn a_measured_partner_can_follow_a_leading_rate_without_a_space() {
    answers(&[
        ("en", "at 60mph2h", "120 mi"),
        ("zh", "以每小时60公里30分钟", "30 km"),
        ("en", "at 2 kW 30m", "1 kWh"),
        ("en", "at 100 watts 30m in kJ", "180 kJ"),
        ("en", "30m at 100 watts in kJ", "180 kJ"),
    ]);
}
