#![forbid(unsafe_code)]
mod support;
use support::{engine, request_without_buttons as request};

#[test]
fn denominator_and_product_adjustments_apply_to_the_measured_price() {
    let reader = engine(&["en"], "en");
    let settings = request("en");
    for (text, expected) in [
        ("12 usd divided by lb + 8%", "12.96 USD/lb"),
        ("100 m divided by sec - 1/2 m/s", "99.5 m/s"),
        ("100 m divided by sec + 10%", "110 m/s"),
        ("30 kg/lb - 2", "29.09 kg/lb"),
        ("$12 * lb - 10%", "10.80 USD·lb"),
        ("$12 * lb-10%", "10.80 USD·lb"),
        ("$12 * lb +8%", "12.96 USD·lb"),
        ("2 * sec -60°", "4"),
        ("2 * lb(-8)", "6 + 9.064720284i"),
    ] {
        let reply = reader.answer(text, &settings);
        assert_eq!(
            reply.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{text}: {:?}",
            reply.parsed
        );
    }
}

#[test]
fn spacing_around_a_signed_function_argument_does_not_change_its_reading() {
    let mut failures = Vec::new();
    for (language, prefix, angle, expected) in [
        ("en", "sec", "60°", "2"),
        ("en", "(sec", "60°)", "2"),
        ("en", "2 * sec", "60°", "4"),
        ("en", "1 + sec", "60°", "3"),
        ("ms", "tan", "45 deg", "−1"),
        ("ro", "cot", "45 deg", "−1"),
        ("rm", "tg", "45 deg", "−1"),
    ] {
        let reader = engine(&[language], "en");
        let settings = request("en");
        for sign in [" - ", " -", "- ", "-"] {
            let text = format!("{prefix}{sign}{angle}");
            let answer = reader.answer(&text, &settings);
            if answer.answers.first().map(|a| a.text.as_str()) != Some(expected) {
                failures.push(format!(
                    "{language} {text}: {:?} {:?}",
                    answer.parsed.map(|p| p.text),
                    answer.error
                ));
            }
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn a_conversion_target_cannot_call_a_function_on_the_following_sign() {
    for (language, connector) in [("es", "en"), ("fil", "sa")] {
        for active in [&[language][..], &[language, "en"], &["en", language]] {
            let reader = engine(active, "en");
            let settings = request("en");
            let reply = reader.answer(&format!("2 kg {connector} lb + 10%"), &settings);
            if reply.error.is_none() {
                assert_eq!(
                    reply.answers[0].text, "4.85 lb",
                    "{active:?}: {:?}",
                    reply.parsed
                );
            }
            for suffix in [" + 10", " +10", "+10"] {
                let text = format!("5 min {connector} sec{suffix}");
                let reply = reader.answer(&text, &settings);
                assert!(
                    reply.error.is_some(),
                    "{active:?} {text}: {:?}",
                    reply.parsed
                );
            }
        }
    }
}

#[test]
fn a_shared_rate_word_needs_parentheses_before_a_function() {
    for languages in [&["it"][..], &["en", "it"], &["it", "en"]] {
        let reader = engine(languages, "en");
        let settings = request("en");
        for text in ["2 per sec 60°", "2 per sec - 60°"] {
            let reply = reader.answer(text, &settings);
            assert!(
                reply.error.is_some(),
                "{languages:?} {text}: {:?}",
                reply.parsed
            );
        }
        for text in [
            "2 per sec(60°)",
            "2 volte sec 60°",
            "2 per sec(-60°)",
            "2 volte sec - 60°",
        ] {
            let reply = reader.answer(text, &settings);
            // With a bare function result both operators are viable.
            let shared = text.starts_with("2 per ") && languages.len() > 1;
            let divide = shared && languages.first() == Some(&"en");
            assert_eq!(
                reply.menus.len(),
                usize::from(shared),
                "{languages:?} {text}"
            );
            assert_eq!(
                reply.answers.first().map(|a| a.text.as_str()),
                Some(if divide { "1" } else { "4" }),
                "{languages:?} {text}: {:?} {:?}",
                reply.parsed,
                reply.error
            );
        }
    }
}

#[test]
fn a_local_rate_spelling_keeps_its_dimension_alongside_english() {
    let mut failures = Vec::new();
    for (language, query, expected) in [
        ("be", "240 км з хуткасцю 60 км/г", "4 h"),
        ("be", "120 км/г у міль/г", "74,56 mph"),
        ("da", "240 km ved 80 km/t", "3 h"),
        ("mk", "120 ден/кг по 2,5 кг", "300,00 MKD"),
        ("tr", "120 km/s kaç mil/saat", "74,56 mph"),
        ("tr", "60 km/s hızla 240 km", "4 h"),
    ] {
        for active in [[language, "en"], ["en", language]] {
            let reader = engine(&active, "en");
            let settings = request(language);
            let reply = reader.answer(query, &settings);
            if reply.answers.first().map(|a| a.text.as_str()) != Some(expected) {
                failures.push(format!(
                    "{active:?} {query}: {:?}, {:?}, {:?}",
                    reply.parsed.map(|p| p.text),
                    reply.answers.first().map(|a| a.text.as_str()),
                    reply.error
                ));
            }
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn a_parenthesized_function_name_cannot_be_skipped_as_a_filler_word() {
    for active in [["az", "en"], ["en", "az"]] {
        let reader = engine(&active, "en");
        let settings = request("en");
        let single = reader.answer("var(1)", &settings);
        assert_eq!(
            single.error.map(|e| e.reason),
            Some(unitcast::Reason::OutOfDomain),
            "{active:?}: {:?}",
            single.parsed
        );
        assert_eq!(single.parsed.unwrap().text, "sample var(1)");
        let pair = reader.answer("var(1,2)", &settings);
        assert_eq!(pair.answers[0].text, "0.5", "{active:?}: {:?}", pair.parsed);
    }
}

#[test]
fn written_division_accepts_a_parenthesized_function_call() {
    for (language, division) in [
        ("en", "divided by"),
        ("es", "dividido por"),
        ("de", "geteilt durch"),
    ] {
        let reader = engine(&[language], "en");
        let settings = request("en");
        for (left, argument, expected) in [
            ("2", "60°", "1"),
            ("100 m", "- 60°", "50 m"),
            ("100 m", "+60°", "50 m"),
        ] {
            let text = format!("{left} {division} sec({argument})");
            let reply = reader.answer(&text, &settings);
            assert_eq!(
                reply.answers.first().map(|a| a.text.as_str()),
                Some(expected),
                "{text}: {:?} {:?}",
                reply.parsed,
                reply.error
            );
        }
    }
}

#[test]
fn an_angle_component_alone_does_not_mark_a_function_argument() {
    let reader = engine(&["en"], "en");
    let settings = request("en");
    let speed = reader.answer("100 m divided by sec - 10 m/s", &settings);
    assert_eq!(speed.answers[0].text, "90 m/s");
    for unit in ["s", "sec"] {
        let text = format!("100 m divided by sec - 10 {unit}");
        let reply = reader.answer(&text, &settings);
        assert_eq!(
            reply.error.map(|e| e.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{text}: {:?}",
            reply.parsed
        );
    }
}

#[test]
fn names_shared_by_units_and_functions_need_parentheses_after_division() {
    let reader = engine(&["en"], "en");
    let settings = request("en");
    let mut failures = Vec::new();
    for (left, name, argument, expected) in [
        ("2", "sec", "1/6 turn", "1"),
        ("12", "min", "3, 4", "4"),
        ("12", "min", "-3, 4", "−4"),
        ("100 m", "sec", "pi", "−100 m"),
        ("100 m", "sec", "- pi rad", "−100 m"),
        ("100 m", "sec", "- 60°", "50 m"),
        ("100 m", "sec", "+60°", "50 m"),
        ("100 m", "sec", "- 1/2 rad", "87.76 m"),
        ("100 m", "sec", "- ½ rad", "87.76 m"),
        ("100 m", "sec", "- 1 1/2 rad", "7.07 m"),
        ("100 m", "sec", "- (1/2 rad)", "87.76 m"),
        ("100 m", "sec", "- (1/2) rad", "87.76 m"),
        ("100 m", "sec", "- (45 + 15)°", "50 m"),
        ("100 m", "sec", "- (pi / 3) rad", "50 m"),
    ] {
        for division in ["divided by", "/"] {
            let prefix = format!("{left} {division} {name}");
            let bare = reader.answer(&format!("{prefix} {argument}"), &settings);
            if bare.error.is_none() {
                failures.push(format!(
                    "{prefix} {argument}: {:?}",
                    bare.parsed.map(|p| p.text)
                ));
            }
            let call = reader.answer(&format!("{prefix}({argument})"), &settings);
            if call.answers.first().map(|a| a.text.as_str()) != Some(expected) {
                failures.push(format!(
                    "{prefix}({argument}): {:?} {:?}",
                    call.parsed.map(|p| p.text),
                    call.error
                ));
            }
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn an_arithmetic_divisor_requires_an_explicit_function_call() {
    let reader = engine(&["en"], "en");
    let settings = request("en");
    for word in ["over", "for", "out of"] {
        for text in [
            format!("12 USD {word} lb + 8%"),
            format!("100 m {word} sec - 10%"),
        ] {
            let reply = reader.answer(&text, &settings);
            assert_eq!(
                reply.error.map(|e| e.reason),
                Some(unitcast::Reason::Syntax),
                "{text}: {:?}",
                reply.parsed
            );
        }
        let text = format!("100 m {word} sec(-60°)");
        let reply = reader.answer(&text, &settings);
        assert_eq!(reply.answers[0].text, "50 m", "{text}: {:?}", reply.parsed);
    }
}

#[test]
fn complete_numeric_amounts_take_a_unit_before_a_percentage_adjustment() {
    let reader = engine(&["en"], "en");
    let settings = request("en");
    for (text, expected) in [
        ("½ lb + 10%", "8.8 oz"),
        ("1½ lb + 10%", "1.65 lb"),
        ("1½ sec + 10%", "1.65 s"),
        ("1k lb + 10%", "1,100 lb"),
        ("1.5 k lb + 10%", "1,650 lb"),
        ("one thousand lb + 10%", "1,100 lb"),
        ("IV lb + 10%", "4.4 lb"),
        ("pi lb + 10%", "3.46 lb"),
        ("1½ lb(8)", "4.5"),
        ("1k lb(8)", "3,000"),
    ] {
        let reply = reader.answer(text, &settings);
        assert_eq!(
            reply.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{text}: {:?}",
            reply.parsed
        );
    }
}
