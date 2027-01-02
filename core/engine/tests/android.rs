#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]
#![allow(clippy::arithmetic_side_effects)]

//! Checks that use the app's resources and requests. They belong in this
//! integration test so that the engine itself has no platform dependencies.

#[path = "support/cover.rs"]
mod cover;
#[path = "support/pool.rs"]
mod pool;
mod support;

use crate::vocabulary::{Phrases, words_of};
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

const RESOURCES: &str = concat!(
    env!("CARGO_MANIFEST_DIR"),
    "/../../android/app/src/main/res"
);

/// An ordinary day, and days on which something could pass or not exist.
const DAYS: [&str; 4] = [
    "2027-04-10T09:20:00Z",
    "2028-02-29T23:30:00Z",
    "2029-12-31T20:15:00Z",
    "2031-07-05T04:00:00Z",
];

/// The examples of an empty field in one language and script.
struct Examples {
    code: String,
    request: Request,
    currency: &'static str,
    /// How the language writes `{a} in {b}`.
    target: String,
    /// The group and the query of each line in words.
    worded: Vec<(char, String)>,
}

fn lines(path: &str) -> Vec<(char, String)> {
    fs::read_to_string(format!("{RESOURCES}/{path}"))
        .unwrap()
        .lines()
        .filter(|line| line.starts_with(|c: char| c.is_ascii_digit()))
        .map(|line| (line.chars().next().unwrap(), line[2..].to_owned()))
        .collect()
}

fn all_examples() -> Vec<Examples> {
    // The region defaults agree with the app's likely subtags except for
    // the traditional script override. Currency codes come from java.util.Currency.
    let currencies = include_str!("fixtures/local_currency.txt")
        .lines()
        .map(|line| line.split_once(' ').unwrap())
        .collect::<BTreeMap<_, _>>();
    fs::read_dir(RESOURCES)
        .unwrap()
        .filter_map(|dir| {
            let name = dir.unwrap().file_name().into_string().unwrap();
            let suffix = name.strip_prefix("values")?;
            let xml = fs::read_to_string(format!("{RESOURCES}/{name}/strings.xml")).ok()?;
            let (_, language) = xml.split_once(r#"<string name="language">"#)?;
            let code = language.split_once("</string>").unwrap().0.to_owned();
            let mut request = request(&code);
            if suffix == "-b+zh+Hant" {
                request.locale.region = "TW".into();
            }
            request.locale.hour24 = true;
            request.zone = "UTC".into();
            request.now = DAYS[0].parse().unwrap();
            request.count = 1;
            let currency = currencies[request.locale.region.as_str()];
            request.local.insert(currency.into());
            let file = format!("raw{suffix}/examples.txt");
            let text = fs::read_to_string(format!("{RESOURCES}/{file}")).unwrap();
            let target = text.lines().next().unwrap().strip_prefix("target: ");
            Some(Examples {
                code,
                request,
                currency,
                target: target.unwrap().to_owned(),
                worded: lines(&file),
            })
        })
        .collect()
}

/// A shared line as the app writes it for a user, or none if it is not for this currency.
fn written(line: &str, target: &str, decimal: char, currency: &str) -> Option<String> {
    if line.contains("{currency}") && line.contains(currency) {
        return None;
    }
    let line = with_separator(&line.replace("{currency}", currency), decimal);
    Some(match line.split_once(" > ") {
        Some((a, b)) => target.replace("{a}", a).replace("{b}", b),
        None => line,
    })
}

fn with_separator(line: &str, decimal: char) -> String {
    let chars = line.chars().collect::<Vec<_>>();
    (0..chars.len())
        .map(|i| {
            let inside = i > 0 && chars.get(i + 1).is_some_and(char::is_ascii_digit);
            if chars[i] == '.' && inside && chars[i - 1].is_ascii_digit() {
                decimal
            } else {
                chars[i]
            }
        })
        .collect()
}

fn first_answer(e: &Engine, text: &str, r: &Request) -> String {
    plain_answer(&e.answer(text, r), r)
}

/// The first answer without the separators of the country, or the error.
fn plain_answer(result: &Response, r: &Request) -> String {
    let Some(answer) = result.answers.first() else {
        return format!("{:?}", result.error);
    };
    let mut rest = answer.text.chars().peekable();
    let mut plain = String::new();
    while let Some(c) = rest.next() {
        let inside = rest.peek().is_some_and(char::is_ascii_digit)
            && plain.ends_with(|last: char| last.is_ascii_digit());
        if inside && c == r.locale.decimal_separator {
            plain.push('.');
        } else if !matches!(c, '.' | ',') && !(inside && Some(c) == r.locale.group_separator) {
            plain.push(c);
        }
    }
    plain
}

/// Money without a target is converted to the currency of the country.
fn depends_on_country(group: char, line: &str) -> bool {
    group == '2' || line.contains("{currency}")
}

/// Whether the first answer is an amount of money, or has a price in its unit.
fn is_money(result: &Response, r: &Request) -> bool {
    let mut words = result.answers.first().into_iter().flat_map(|answer| {
        answer
            .unit
            .split(|c: char| !c.is_alphabetic())
            .collect::<Vec<_>>()
    });
    words.any(|word| word == "tomans" || r.rates.values.contains_key(word))
}

/// The app has two lists: one in symbols for all languages, and one in the words of each language.
/// The active languages of a line change by turns. Each phrase of a language that the lines in symbols have is asked
/// in every group of them, and each line in some of the languages.
#[test]
fn examples_have_the_right_answer_in_every_language() {
    let all = all_examples();
    let seen = all.iter().map(|x| x.code.clone()).collect::<BTreeSet<_>>();
    assert_eq!(seen, language_codes().map(String::from).collect());
    let shared = lines("raw/shared_examples.txt");
    let mut english = request("en");
    english.locale.hour24 = true;
    english.zone = "UTC".into();
    english.now = DAYS[0].parse().unwrap();
    english.count = 1;
    let currencies = all.iter().map(|x| x.currency).collect::<BTreeSet<_>>();
    let expected = pool::map(currencies.iter().enumerate(), 8, |(index, currency)| {
        let e = engine(&["en"], "en");
        let mut r = english.clone();
        r.local.insert((*currency).into());
        shared
            .iter()
            .filter(|(group, line)| index == 0 || depends_on_country(*group, line))
            .filter_map(|(group, line)| {
                let text = written(line, "{a} in {b}", '.', currency)?;
                let answer = first_answer(&e, &text, &r);
                let country = if depends_on_country(*group, line) {
                    *currency
                } else {
                    ""
                };
                Some(((country, text), answer))
            })
            .collect::<Vec<_>>()
    });
    let expected = expected.into_iter().flatten().collect::<BTreeMap<_, _>>();
    let failures = pool::map(all.iter().enumerate(), 8, |(turn, x)| {
        let code = x.code.as_str();
        let mut issues = vec![];
        // The names of units in the answers do not matter here.
        let with_english = if turn % 2 == 0 {
            vec![code, "en"]
        } else {
            vec!["en", code]
        };
        let setups = [vec![code], with_english];
        let engines = setups.each_ref().map(|active| engine(active, "en"));
        let known = Phrases::of(code);
        let own = &x.request.locale;
        let lines = shared
            .iter()
            .enumerate()
            .filter_map(|(index, (group, line))| {
                let text = written(line, &x.target, own.decimal_separator, x.currency)?;
                Some((index, *group, line, text))
            });
        let lines = cover::cover(lines.collect(), |(index, group, _, text)| {
            let phrases = known.within(&words_of(text)).into_iter();
            let mut keys = phrases.map(|phrase| (*group, phrase)).collect::<Vec<_>>();
            if index % 16 == turn % 16 {
                keys.push((*group, format!("line {index}")));
            }
            keys
        });
        for (index, group, line, text) in lines {
            let side = (index + turn) % setups.len();
            let actual = first_answer(&engines[side], &text, &x.request);
            let country = if depends_on_country(group, line) {
                x.currency
            } else {
                ""
            };
            let in_english = written(line, "{a} in {b}", '.', x.currency).unwrap();
            let same = &expected[&(country, in_english)];
            if actual != *same || actual.starts_with("Some(") {
                issues.push(format!("{:?} {text}: {actual}, not {same}", setups[side]));
            }
        }
        // The user may write numbers in another way than the language does.
        let mut foreign = x.request.clone();
        let other = if own.decimal_separator == '.' {
            "de"
        } else {
            "en"
        };
        foreign.locale = request(other).locale;
        foreign.locale.hour24 = true;
        for (index, (group, line)) in x.worded.iter().enumerate() {
            let text = with_separator(line, own.decimal_separator);
            let result = engines[0].answer(&text, &x.request);
            let answer = plain_answer(&result, &x.request);
            let wrong = matches!(group, '2' | '7') && !is_money(&result, &x.request);
            let is_past = *group == '4' && answer.starts_with('−');
            if answer.starts_with("Some(") || wrong || is_past {
                issues.push(format!("{code} {text}: {answer}"));
            }
            let abroad = with_separator(line, foreign.locale.decimal_separator);
            // Without a decimal separator only the other active language is new.
            let is_asked = abroad != text || index % 4 == turn % 4;
            if is_asked && first_answer(&engines[1], &abroad, &foreign) != answer {
                let actual = first_answer(&engines[1], &abroad, &foreign);
                issues.push(format!("{:?} {abroad}: {actual}, not {answer}", setups[1]));
            }
            for day in DAYS.iter().skip(1).filter(|_| *group == '4') {
                let mut r = x.request.clone();
                r.now = day.parse().unwrap();
                let actual = first_answer(&engines[0], &text, &r);
                if actual.starts_with("Some(") || actual.starts_with('−') {
                    issues.push(format!("{code} {day} {text}: {actual}"));
                }
            }
        }
        issues
    });
    let failures = failures.concat();
    assert!(
        failures.is_empty(),
        "{} examples\n{}",
        failures.len(),
        failures.join("\n")
    );
}
