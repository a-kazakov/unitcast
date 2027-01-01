#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
mod support;
use unitcast::{InvalidRates, Rates};
use unitcast_number::{decimal, integer};

fn sample(extra: usize) -> String {
    let main = r#""eur":9.3e-1,"gbp":0.7,"aud":1.5,"jpy":156,"cny":6.7,"chf":0.8,"pi":4"#;
    let others = ('a'..='e')
        .flat_map(|a| ('a'..='z').map(move |b| format!(r#""x{a}{b}":2.5"#)))
        .take(extra)
        .collect::<Vec<_>>()
        .join(",");
    format!(r#"{{"date":"2026-12-29","usd":{{{main},{others}}}}}"#)
}

#[test]
fn rates_are_exact_dated_and_complete() {
    let s = sample(130);
    let rates = Rates::parse(&s).unwrap();
    assert_eq!(rates.date.to_string(), "2026-12-29");
    assert_eq!(rates.values["EUR"], decimal("0.93").unwrap());
    assert_eq!(rates.values["USD"], integer(1));
    assert!(!rates.values.contains_key("PI"));
    assert!(!rates.values.contains_key("eur"));
    for bad in [
        "".into(),
        "<html>usd</html>".into(),
        s.trim_end_matches('}').into(),
        s.replace("gbp", "abc"),
        s.replace("1.5", "0"),
        s.replace("12-29", "13-29"),
        r#"{"date":"2026-12-29","usd":{"eur":0.9,"jpy":162.7,"gbp":0.7,"cny":6.7}}"#.into(),
    ] {
        assert!(Rates::parse(&bad).is_err(), "{bad}");
    }
}

#[test]
fn enough_valid_quotes_are_required_before_inserting_the_base() {
    // Six main rates count. The excluded symbol and the implied base do not.
    assert_eq!(Rates::parse(&sample(93)), Err(InvalidRates::Incomplete));
    assert_eq!(Rates::parse(&sample(94)).unwrap().values.len(), 101);
}

#[test]
fn only_more_expensive_currencies_gain_extra_digits() {
    let engine = support::engine(&["en"], "en");
    let mut request = support::request("en");
    for (rate, expected) in [
        ("0.02", "2.47 EUR"),
        ("0.01", "1.23 EUR"),
        ("0.005", "0.61728 EUR"),
    ] {
        std::sync::Arc::make_mut(&mut request.rates)
            .values
            .insert("EUR".into(), decimal(rate).unwrap());
        let result = engine.answer("123.456 USD in EUR", &request);
        assert_eq!(result.answers.first().unwrap().text, expected);
    }
}
