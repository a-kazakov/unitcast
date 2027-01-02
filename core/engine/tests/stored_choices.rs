#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

mod support;

use support::{engine, request_without_buttons as request};
use unitcast::{Pick, Reason};

#[test]
fn a_selected_standard_applies_to_a_repeated_name_until_both_are_chosen() {
    let reader = engine(&["it", "en"], "en");
    let text = "(3 h at 40 gal/h) at 6.5 USD/gal";
    let mut r = request("en");
    r.picks
        .push(Pick::decode("11:14:1*imperial-gallon^1").unwrap());
    let result = reader.answer(text, &r);
    assert_eq!(result.answers.first().unwrap().text, "780.00 USD");
    assert_eq!(
        result.parsed.unwrap().text,
        "3 hours × 40 imperial gallons/hour × 6.5 USD/imperial gallon"
    );

    // A previous default is weaker than a user selection.
    r.picks
        .push(Pick::decode("29:32:1*gallon^1:default").unwrap());
    let result = reader.answer(text, &r);
    assert_eq!(result.answers.first().unwrap().text, "780.00 USD");
    assert!(
        result
            .readings
            .iter()
            .any(|p| p.encode() == "29:32:1*imperial-gallon^1:default")
    );

    // Selecting the second gallon separately requires an actual conversion.
    r.picks.pop();
    r.picks.push(Pick::decode("29:32:1*gallon^1").unwrap());
    let mixed = reader.answer(text, &r);
    assert_eq!(mixed.answers.first().unwrap().text, "936.74 USD");
    assert_eq!(
        mixed.parsed.unwrap().text,
        "3 hours × 40 imperial gallons/hour × 6.5 USD/US gallon"
    );
}

#[test]
fn a_temperature_prefix_resolves_an_unmarked_suffix() {
    let reader = engine(&["ja"], "ja");
    let text = "摂氏55348度を華氏に";
    let mut r = request("ja");
    r.picks
        .push(Pick::decode("7:8:1*fahrenheit^1:default").unwrap());
    let result = reader.answer(text, &r);
    assert_eq!(result.answers.first().unwrap().text, "99,658.4 °F");
    assert!(result.menus.is_empty());
    assert!(result.readings.is_empty());

    // An explicit contrary selection cannot be silently discarded.
    r.picks = vec![Pick::decode("7:8:1*fahrenheit^1").unwrap()];
    let error = reader.answer(text, &r).error.unwrap();
    assert_eq!(error.reason, Reason::Syntax);
    assert_eq!(error.span.text(text), Some("度"));
}

#[test]
fn a_discounted_price_divides_the_total_in_the_saved_currency() {
    let reader = engine(&["sr"], "sr");
    let mut r = request("sr");
    r.picks.push(Pick::decode("4:10:1*RSD^1:default").unwrap());
    let result = reader.answer("800 dinara / (5000 RSD/EUR - 20%)", &r);
    assert_eq!(result.answers.first().unwrap().text, "0,20 EUR");
    assert_eq!(
        result.parsed.unwrap().text,
        "800 RSD ÷ (5000 RSD/EUR − 20% × 5000 RSD/EUR)"
    );
}

#[test]
fn a_saved_currency_cannot_join_two_questions_without_an_operator() {
    let reader = engine(&["sr"], "sr");
    let mut r = request("sr");
    for pick in ["37:43:1*RSD^1:default", "37:43:1*BHD^1"] {
        r.picks = vec![Pick::decode(pick).unwrap()];
        let result = reader.answer("5000 din u evrima 20% popusta na 800 dinara", &r);
        assert!(result.answers.is_empty());
        assert_eq!(result.error.unwrap().reason, Reason::MissingOperator);
    }
}
