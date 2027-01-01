#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;
use support::{engine, request};

#[test]
fn a_rate_and_a_constant_keep_their_meaning_in_parentheses() {
    for (language, query, expected) in [
        ("en", "$30/h for 30m", "7.50 USD"),
        ("fr", "10 cm / pi", "1.59 cm"),
        ("de", "100 Euro pro Tag für eine Woche", "350.00 EUR"),
        ("es", "100 euros al día por una semana", "350.00 EUR"),
        ("ar", "100 ريال في اليوم لمدة أسبوع", "350.00 SAR"),
        ("ko", "시간당 15달러 * 90분", "11.25 USD"),
        ("ja", "日給5000円で3日", "7,500.00 JPY"),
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
        ("de", "8 Stunden pro Tag für 5 Tage in Stunden"),
        ("es", "8 horas al día durante 5 días en horas"),
        ("ar", "8 ساعات في اليوم لمدة 5 أيام إلى ساعات"),
        ("ko", "시속 60km를 초속으로"),
        ("ja", "時速60キロを秒速に"),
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
