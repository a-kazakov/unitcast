#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::{engine, request};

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
fn a_total_after_a_recipient_count_is_shared() {
    check("ja", &[("4人で96ユーロ", "24.00 EUR/person")]);
    check(
        "en",
        &[
            ("4 people for 96 euros", "24.00 EUR/person"),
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
