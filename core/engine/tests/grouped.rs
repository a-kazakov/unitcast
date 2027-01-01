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

#[test]
fn shorter_phrases_remain_available_in_a_quotient() {
    for (language, query, expected) in [
        ("de", "5 Stunden für 20 Euro pro Stunde", "50.00 EUR"),
        ("es", "5 horas a 30 euros por hora", "75.00 EUR"),
        ("ar", "500 غرام ب10 دولار للكيلو", "2.50 USD"),
        ("ko", "시급 10000원으로 5시간", "25,000.00 KRW"),
        ("ja", "時給1000円で5時間", "2,500.00 JPY"),
        ("ca", "15 euros l'hora per 8 hores", "60.00 EUR"),
        ("ca", "10 grams per cent grams", "0.05"),
        ("it", "10 euro l'ora per 8 ore", "40.00 EUR"),
        ("he", r#"5 ק"ג ב-10 ש"ח לק"ג"#, "25.00 ILS"),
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

#[test]
fn a_group_still_has_a_start_and_an_end_for_rates_and_discounts() {
    for (language, query, expected) in [
        ("de", "mit 60 km/h für 240 km", "2 h"),
        ("en", "at 60 mph for 240 miles", "2 h"),
        ("en", "80 € 20% off", "32.00 EUR"),
        ("en", "$80 - 20% off", "32.00 USD"),
        ("ro", "5 kg la 12 lei pe kg", "30.00 RON"),
        ("mk", "5 кг по 60 денари за кг", "150.00 MKD"),
    ] {
        let reader = engine(&[language], "en");
        let settings = request("en");
        let plain = reader.answer(query, &settings);
        let grouped = reader.answer(&format!("({query})"), &settings);
        assert_eq!(grouped.answers, plain.answers, "{query}");
        let half = reader.answer(&format!("({query}) / 2"), &settings);
        assert_eq!(
            half.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}"
        );
    }
}

#[test]
fn a_temperature_target_is_still_a_target_inside_parentheses() {
    let reader = engine(&["si"], "en");
    let settings = request("en");
    let query = "අංශක 38 ෆැරන්හයිට් වලින්";
    let plain = reader.answer(query, &settings);
    assert_eq!(plain.answers[0].text, "100.4 °F");
    let grouped = reader.answer(&format!("({query})"), &settings);
    assert_eq!(grouped.answers, plain.answers);
}

#[test]
fn grouped_prices_and_speeds_keep_their_written_divisor() {
    let reader = engine(&["en"], "en");
    let settings = request("en");
    for (query, expected) in [
        ("5 kg at ($3)/lb", "33.07 USD"),
        ("5 kg at ($3) per lb", "33.07 USD"),
        ("5 kg at ($3 + $1)/lb / 2", "22.05 USD"),
        ("150 km at (60 km)/h in hours", "2.5 h"),
        ("240 miles at (60 miles + 20 miles)/h / 2", "1.5 h"),
        ("240 miles at (80 miles)/h * 2", "6 h"),
        ("240 miles at (60 miles + 20 miles) / 2 h / 2", "3 h"),
        ("240 miles at 80 miles / 2 h / 2", "3 h"),
        ("5 kg at $3/2 lb / 2", "8.27 USD"),
    ] {
        let response = reader.answer(query, &settings);
        assert_eq!(
            response.answers.first().map(|a| a.text.as_str()),
            Some(expected),
            "{query}: {:?} {:?}",
            response.parsed,
            response.error
        );
    }
    for query in ["5 kg at ($3)/L", "5 kg at ($3 + $1)/L"] {
        assert!(reader.answer(query, &settings).error.is_some(), "{query}");
    }
}
