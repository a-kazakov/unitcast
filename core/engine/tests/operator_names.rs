#![forbid(unsafe_code)]
mod support;
use support::{engine, request};

#[test]
fn denominator_and_product_adjustments_apply_to_the_measured_price() {
    let reader = engine(&["en"], "en");
    let settings = request("en");
    for (text, expected) in [
        ("12 usd divided by lb + 8%", "12.96 USD/lb"),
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
fn a_shared_rate_word_can_multiply_a_function_with_an_angle_argument() {
    for languages in [&["it"][..], &["en", "it"], &["it", "en"]] {
        let reader = engine(languages, "en");
        let settings = request("en");
        for text in ["2 per sec 60°", "2 volte sec 60°"] {
            let reply = reader.answer(text, &settings);
            assert_eq!(
                reply.answers.first().map(|a| a.text.as_str()),
                Some("4"),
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
