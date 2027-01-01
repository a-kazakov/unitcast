#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;
use support::{engine, request};

#[test]
fn a_rate_and_a_constant_keep_their_meaning_in_parentheses() {
    for (language, query, expected) in [
        ("en", "$30/h for 30m", "7.50 USD"),
        ("fr", "10 cm / pi", "1.59 cm"),
        ("ru", "100 рублей в день за неделю", "350.00 RUB"),
    ] {
        let reader = engine(&[language], "en");
        let settings = request("en");
        let plain = reader.answer(query, &settings).parsed.unwrap().text;
        let wrapped = reader.answer(&format!("({query})"), &settings);
        assert_eq!(wrapped.parsed.unwrap().text, plain, "{query}");
        let half = reader.answer(&format!("({query}) / 2"), &settings);
        assert_eq!(
            half.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}"
        );
    }
}

#[test]
fn a_grouped_conversion_cannot_promote_the_unit_to_a_scale() {
    for (language, query) in [
        ("en", "100m ft"),
        ("hu", "1,80 m lábban"),
        ("ru", "8 часов в день за 5 дней в часах"),
    ] {
        let reader = engine(&[language], "en");
        let settings = request(language);
        let plain = reader.answer(query, &settings).parsed.unwrap().text;
        let half = reader.answer(&format!("({query}) / 2"), &settings);
        if half.error.is_none() {
            let line = half.parsed.unwrap().text;
            assert!(line.contains(&plain), "{query}: {line} lost {plain}");
        }
    }
}

#[test]
fn shorter_phrases_remain_available_in_a_quotient() {
    for (language, query, expected) in [
        ("ca", "15 euros l'hora per 8 hores", "60.00 EUR"),
        ("ca", "10 grams per cent grams", "0.05"),
        ("it", "10 euro l'ora per 8 ore", "40.00 EUR"),
        ("he", r#"5 ק"ג ב-10 ש"ח לק"ג"#, "25.00 ILS"),
        ("ru", "5 часов за 500 рублей в час", "1,250.00 RUB"),
    ] {
        let reader = engine(&[language], "en");
        let settings = request("en");
        let plain = reader.answer(query, &settings).parsed.unwrap().text;
        let half = reader.answer(&format!("({query}) / 2"), &settings);
        assert_eq!(half.error, None, "{query}");
        assert_eq!(half.answers[0].text, expected, "{query}");
        assert!(half.parsed.unwrap().text.contains(&plain), "{query}");
    }
}
