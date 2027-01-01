#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
use unitcast::Rates;
use unitcast_number::{decimal, integer};

fn sample() -> String {
    let main = r#""eur":9.3e-1,"gbp":0.7,"aud":1.5,"jpy":156,"cny":6.7,"chf":0.8,"pi":4"#;
    let others = ('a'..='e')
        .flat_map(|a| ('a'..='z').map(move |b| format!(r#""x{a}{b}":2.5"#)))
        .collect::<Vec<_>>()
        .join(",");
    format!(r#"{{"date":"2026-12-29","usd":{{{main},{others}}}}}"#)
}

#[test]
fn rates_are_exact_dated_and_complete() {
    let s = sample();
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
