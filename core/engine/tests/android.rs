#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

//! Checks that use the app's resources and requests. They belong in this
//! integration test so that the engine itself has no platform dependencies.

#[path = "support/pool.rs"]
mod pool;
mod support;

use std::{
    collections::{BTreeMap, BTreeSet},
    fs,
};
use support::*;
use unitcast::*;

fn home(country: &str, currency: &str, uses: &[(&str, f64)]) -> Request {
    let mut r = request("en");
    r.local.insert(currency.into());
    r.locale.region = country.into();
    let rows = uses
        .iter()
        .map(|(id, n)| format!("{n}\t{}\t{id}", r.now.as_millisecond()))
        .collect::<Vec<_>>();
    r.favourites = Scores::decode(&rows.join("\n"));
    r
}

fn answers(e: &Engine, text: &str, r: &Request) -> Vec<String> {
    let result = e.answer(text, r);
    assert_eq!(result.error, None, "{text}");
    result.answers.into_iter().map(|a| a.key.unwrap()).collect()
}

fn starters(e: &Engine, r: &Request) -> Vec<String> {
    e.answer("", r)
        .buttons
        .unwrap()
        .into_iter()
        .map(|b| b.key)
        .collect()
}

#[test]
fn local_first_keeps_every_other_choice() {
    let e = engine(&["en"], "en");
    let ordinary = request("en");
    let usual = answers(&e, "100 usd", &ordinary);
    let buttons = starters(&e, &ordinary);
    for (country, currency) in [("BR", "BRL"), ("IN", "INR"), ("NO", "NOK"), ("ZA", "ZAR")] {
        let mut r = home(country, currency, &[]);
        let prepend = |keys: &[String]| std::iter::once(currency.into()).chain(keys.to_vec());
        assert_eq!(
            answers(&e, "100 usd", &r),
            prepend(&usual).collect::<Vec<_>>()
        );
        // Keep the starter order fixed while changing only the local currency,
        // as the app's sample requests do.
        r.locale.region.clone_from(&ordinary.locale.region);
        assert_eq!(
            starters(&e, &r),
            prepend(&buttons).take(24).collect::<Vec<_>>()
        );
    }
    assert_eq!(
        answers(&e, "100 pln", &ordinary),
        answers(&e, "100 pln", &home("PL", "PLN", &[]))
    );
}

#[test]
fn repeated_uses_outweigh_the_region() {
    let e = engine(&["en"], "en");
    let yen = [("JPY", 3.)];
    assert_eq!(
        &answers(&e, "100 usd", &home("KR", "KRW", &yen))[..2],
        ["JPY", "KRW"]
    );
    assert_eq!(&starters(&e, &home("IN", "INR", &yen))[..2], ["JPY", "INR"]);
    for (n, expected) in [(1., "100 CAD → EUR"), (2., "100 USD → EUR")] {
        let r = home("CA", "CAD", &[("USD", n)]);
        assert_eq!(e.answer("$100 in EUR", &r).parsed.unwrap().text, expected);
    }
}

#[test]
fn a_shared_sign_keeps_its_menu() {
    let e = engine(&["en"], "en");
    let options = |result: Response| {
        assert_eq!(result.menus.len(), 1);
        result.menus[0]
            .options
            .iter()
            .map(|option| option.name.clone())
            .collect::<Vec<_>>()
    };
    let ordinary = options(e.answer("$100", &request("en")));
    for (country, currency) in [("SG", "SGD"), ("CA", "CAD"), ("AU", "AUD"), ("US", "USD")] {
        let result = e.answer("$100", &home(country, currency, &[]));
        assert_eq!(
            result.parsed.as_ref().unwrap().text,
            format!("100 {currency}")
        );
        let mut expected = ordinary.clone();
        expected.retain(|name| name != currency);
        expected.insert(0, currency.into());
        assert_eq!(options(result), expected);
    }
}

#[test]
fn buttons_disambiguate_for_the_current_scores() {
    let e = engine(&["en"], "en");
    for n in [1., 4.] {
        let mut r = home("US", "USD", &[("imperial-gallon", n), ("gallon", 0.5)]);
        r.local.clear();
        std::sync::Arc::make_mut(&mut r.rates).values.clear();
        let buttons = e.answer("5 ", &r).buttons.unwrap();
        let button = buttons.iter().find(|b| b.key == "gallon").unwrap();
        assert_eq!(button.text, "US gal");
    }
}

#[test]
fn examples_are_queries_in_their_own_language() {
    // The region defaults agree with the app's likely subtags except for
    // the traditional script override. Currency codes come from java.util.Currency.
    let currencies = include_str!("fixtures/local_currency.txt")
        .lines()
        .map(|line| line.split_once(' ').unwrap())
        .collect::<BTreeMap<_, _>>();
    let mut seen = BTreeSet::new();
    let mut failures = vec![];
    let folders = fs::read_dir(concat!(
        env!("CARGO_MANIFEST_DIR"),
        "/../../android/app/src/main/res"
    ))
    .unwrap();
    let checks = pool::map(folders, 8, |dir| {
        let folder = dir.unwrap().path();
        let file = folder.join("strings.xml");
        if !file.is_file() {
            return None;
        }
        let xml = fs::read_to_string(file).unwrap();
        let (_, language) = xml.split_once(r#"<string name="language">"#)?;
        let code = language.split_once("</string>").unwrap().0;
        let mut issues = vec![];
        let list = xml
            .split_once(r#"<string-array name="examples">"#)
            .unwrap()
            .1
            .split_once("</string-array>")
            .unwrap()
            .0;
        let examples = list
            .split("<item>")
            .skip(1)
            .map(|item| item.split_once("</item>").unwrap().0.replace("\\'", "'"))
            .collect::<Vec<_>>();
        assert!((1..=7).contains(&examples.len()), "{code}");
        let e = engine(&[code], code);
        let mut r = request(code);
        if folder.ends_with("values-b+zh+Hant") {
            r.locale.region = "TW".into();
        }
        r.locale.hour24 = false;
        let local = currencies[r.locale.region.as_str()];
        r.local.insert(local.into());
        for (index, text) in examples.iter().enumerate() {
            let result = e.answer(text, &r);
            if result.error.is_some() || result.answers.is_empty() {
                issues.push(format!("{code} {text} {:?}", result.error));
            } else if index == 0 && result.answers[0].key.as_deref() != Some(local) {
                issues.push(format!(
                    "{code} {text} expected {local}, got {}",
                    result.answers[0].text
                ));
            }
        }
        Some((code.to_owned(), issues))
    });
    for (code, issues) in checks.into_iter().flatten() {
        seen.insert(code);
        failures.extend(issues);
    }
    assert_eq!(seen, language_codes().map(String::from).collect());
    failures.sort();
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}
