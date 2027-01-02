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
use unicode_normalization::char::is_combining_mark;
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
    e.answer("", r).buttons.into_iter().map(|b| b.key).collect()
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
        let buttons = e.answer("5 ", &r).buttons;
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

/// What the button for a unit says to a user who uses it most.
fn button(e: &Engine, code: &str, key: &str) -> Option<String> {
    let mut r = request(code);
    r.favourites = Scores::decode(&format!("9\t{}\t{key}", r.now.as_millisecond()));
    let mut row = e.answer("", &r).buttons.into_iter();
    row.find(|b| b.key == key).map(|b| b.text)
}
/// The units in the lines, simple and compound ones, each with its key.
fn units_of(lines: &[(char, String)], e: &Engine, r: &Request) -> BTreeMap<String, String> {
    lines
        .iter()
        .flat_map(|(_, line)| line.split([' ', '+', '(', ')']))
        .filter(|word| word.starts_with(char::is_alphabetic))
        .filter_map(|unit| {
            let answers = e.answer(&format!("2 {unit} in {unit}"), r).answers;
            Some((unit.to_owned(), answers.first()?.key.clone()?))
        })
        .collect()
}
/// The text with the spelling of the button for a unit that has another one. A part of a word, a compound or a sum does not
/// count, and neither does a part of the spelling of a button. After 1 the unit may have a different form.
fn with_unit(
    text: &str,
    unit: &str,
    [one, many]: &[String; 2],
    buttons: &[String],
) -> Option<String> {
    let inside = |c: char| c.is_ascii_alphanumeric() || "/^*+.".contains(c);
    let is_in_button = |at: usize| {
        buttons.iter().filter(|b| b.as_str() != unit).any(|b| {
            let mut places = text.match_indices(b.as_str());
            places.any(|(start, _)| start <= at && at + unit.len() <= start + b.len())
        })
    };
    let (at, _) = text.match_indices(unit).find(|(at, _)| {
        !text[..*at].ends_with(inside)
            && !text[at + unit.len()..].starts_with(inside)
            && !is_in_button(*at)
    })?;
    let is_one = text[..at].split_whitespace().last() == Some("1");
    let other = if is_one { one } else { many };
    if other == unit {
        return None;
    }
    Some(format!(
        "{}{other}{}",
        &text[..at],
        &text[at + unit.len()..]
    ))
}
/// Whether the button has each factor of the unit as it is written, with more words or spaces.
fn only_adds(button: &str, unit: &str) -> bool {
    let adds = |(factor, written): (&str, &str)| {
        let words = factor.split(' ').collect::<Vec<_>>();
        (0..words.len())
            .any(|start| (start..words.len()).any(|end| words[start..=end].concat() == written))
    };
    let [button, unit] = [button, unit].map(|text| text.split('/').collect::<Vec<_>>());
    button.len() == unit.len() && button.into_iter().zip(unit).all(adds)
}

/// Characters in the spellings of buttons that are not on every keyboard, and what the engine reads in the same way.
const TYPED_SIGNS: [(&str, &str); 6] = [
    ("॰", ""),
    ("״", "\""),
    ("׳", "'"),
    ("²", "2"),
    ("³", "3"),
    ("·", "*"),
];

/// Without °, the rest of a symbol can mean something else.
fn typed(button: &str) -> String {
    let button = button.replace('°', "");
    TYPED_SIGNS
        .iter()
        .fold(button, |text, (sign, plain)| text.replace(sign, plain))
}

#[test]
fn only_the_units_of_a_line_change() {
    let r = request("en");
    for (active, line, expected) in [
        (["ar", "en"], "42.195 km / 11 km/h", "42.195 كم / 11 كم/س"),
        (
            ["ar", "en"],
            "10 lb/ft2 in kg/m2",
            "10 رطل/قدم2 in كغم/متر2",
        ),
        (["ja", "en"], "20 L/min in m³/h", "20 L/分 in m3/時間"),
        (["ko", "en"], "9.81 m/s^2 * 3 s", "9.81 m/s2 * 3 초"),
        (["es", "en"], "45 L * 1.75 EUR/L", "45 l * 1.75 EUR/l"),
        (["ar", "en"], "9 L/100km", "9 لتر/100 كم"),
        (
            ["de", "en"],
            "1 h - 20 s in h+min",
            "1 Std. - 20 Sek. in Std.+Min.",
        ),
        (["ar", "en"], "27\" in cm", "27\" in سم"),
        (["ja", "en"], "cos(60°) + 15%", "cos(60°) + 15%"),
        (["ko", "en"], "13:05 + 95 min", "13:05 + 95 분"),
        (["es", "en"], "2 weeks in days", "2 sem. in d"),
        // A compound can have a symbol without one for its parts, in every language.
        (["en", "es"], "65 mi/h in km/h", "65 mph in km/h"),
        (["ko", "en"], "65 mi/h in km/h", "65 mph in km/h"),
        (["ja", "en"], "100 km/h in mi/h", "100 km/h in mph"),
        (["en", "ko"], "3000 rev/min * 2 min", "3000 rpm * 2 min"),
        (["en", "es"], "50 Mbit/s * 2 h", "50 Mbps * 2 h"),
        // The button only adds a word to the unit, which is the shorter text.
        (["en", "ko"], "100 L in gal", "100 L in gal"),
        (["de", "en"], "100 L in gal", "100 l in gal"),
        // A symbol with the exponent replaces the written one.
        (["ar", "en"], "80 kg * 9.81 m/s2", "80 كغم * 9.81 م/ث2"),
        // The symbols are on no keyboard of these languages. The name is there only if the language does not have the
        // letters, or if it is not longer.
        (["en", "es"], "230 V / 50 ohm", "230 V / 50 ohm"),
        (["ko", "en"], "230 V / 50 ohm", "230 V / 50 옴"),
        (["en", "ja"], "34.5 deg in deg+m+s", "34.5 deg in deg+m+s"),
        (["es", "en"], "2 rad in deg", "2 rad in deg"),
        // The button has this compound unit in international symbols.
        (["de", "en"], "11 km/h", "11 km/h"),
        // The first query language decides, whatever language the answers use.
        (["en", "ja"], "11 km * 2 h", "11 km * 2 h"),
        (["de", "en"], "no query", "no query"),
    ] {
        for shown in active {
            let e = engine(&active, shown);
            assert_eq!(e.in_own_symbols(line, &r), expected, "{active:?} {shown}");
        }
    }
}

/// The blocks of the letters in the texts of the app, which are in the language itself.
fn blocks(code: &str) -> BTreeSet<u32> {
    let texts = fs::read_dir(RESOURCES).unwrap().filter_map(|dir| {
        let text = fs::read_to_string(dir.unwrap().path().join("strings.xml")).ok()?;
        text.contains(&format!(r#"<string name="language">{code}</string>"#))
            .then_some(text)
    });
    let letters = texts.collect::<String>();
    letters
        .chars()
        .filter(|c| !c.is_ascii() && c.is_alphabetic())
        .map(block)
        .collect()
}

/// Latin letters with accents and the scripts of East Asia each fill several blocks.
fn block(c: char) -> u32 {
    match u32::from(c) {
        0x80..=0x24f => 0x80,
        0x2e80.. => 0x2e80,
        code => code >> 7,
    }
}

/// Whether the ordinary keyboard of a language has it: its letters and digits, those of codes and formulas, and the
/// characters that all keyboards have. The marks and joiners that the spelling of a language needs are letters here.
fn can_be_typed(c: char, own: &BTreeSet<u32>) -> bool {
    let is_digit = c.is_numeric() && !"⁰¹²³⁴⁵⁶⁷⁸⁹½¼¾".contains(c);
    let is_letter = c.is_alphabetic() || is_combining_mark(c);
    c.is_ascii()
        || "€£¥\u{200c}\u{200d}".contains(c)
        || ((is_digit || is_letter) && !"µºª".contains(c) && own.contains(&block(c)))
}

#[test]
fn everybody_can_type_the_examples_in_words() {
    let mut failures = vec![];
    for x in all_examples() {
        let own = blocks(&x.code);
        for (_, line) in &x.worded {
            if !line.chars().all(|c| can_be_typed(c, &own)) {
                failures.push(format!("{} {line}", x.code));
            }
        }
    }
    assert_eq!(failures, Vec::<String>::new());
}

/// The app has two lists: one in symbols for all languages, and one in the words of each language.
/// The active languages rotate from line to line. Each phrase of a language that the lines in symbols have is asked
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
    let units = units_of(&shared, &engine(&["en"], "en"), &english);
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
        // What each button says in the language itself, if the spelling of the line means the same there. That one is the
        // shorter text, and stays, if the button only adds words or spaces to it.
        let letters = blocks(code);
        let in_own = engine(&[code], code);
        let shown = units
            .iter()
            .filter_map(|(unit, key)| {
                let many = typed(&button(&engines[0], code, key)?);
                let single = in_own.answer(
                    &x.target
                        .replace("{a}", &format!("1 {many}"))
                        .replace("{b}", &many),
                    &x.request,
                );
                let one = single.answers.first().map(|a| typed(&a.unit));
                Some((unit, [one.unwrap_or_else(|| many.clone()), many]))
            })
            .collect::<Vec<_>>();
        let spellings = shown
            .iter()
            .flat_map(|(_, forms)| forms.clone())
            .collect::<Vec<_>>();
        let buttons = shown
            .iter()
            .filter(|(unit, [_, button])| {
                let is_typed = button.chars().all(|c| can_be_typed(c, &letters));
                let is_target = x.target.split(' ').any(|word| word == *unit);
                let [here, there] = [*unit, button]
                    .map(|unit| first_answer(&engines[0], &format!("2 {unit}"), &x.request));
                is_typed && !only_adds(button, unit) && !is_target && here == there
            })
            .collect::<Vec<_>>();
        let lines = shared
            .iter()
            .enumerate()
            .filter_map(|(index, (group, line))| {
                let text = written(line, &x.target, own.decimal_separator, x.currency)?;
                Some((index, *group, line, text))
            });
        let lines = cover::cover(lines.collect(), |(index, group, line, text)| {
            let phrases = known.within(&words_of(text)).into_iter();
            let mut keys = phrases.map(|phrase| (*group, phrase)).collect::<Vec<_>>();
            if index % 16 == turn % 16 {
                keys.push((*group, format!("line {index}")));
            }
            // The symbols of a language depend on the units.
            keys.extend(units_in(line).map(|unit| (' ', unit.to_owned())));
            keys
        });
        let mut seen = BTreeSet::new();
        for (index, group, line, text) in lines {
            let side = (index + turn) % setups.len();
            let country = if depends_on_country(group, line) {
                x.currency
            } else {
                ""
            };
            let in_english = written(line, "{a} in {b}", '.', x.currency).unwrap();
            let same = &expected[&(country, in_english)];
            let actual = first_answer(&engines[side], &text, &x.request);
            if actual != *same || actual.starts_with("Some(") {
                issues.push(format!("{:?} {text}: {actual}, not {same}", setups[side]));
            }
            // The symbols of a language depend on the units, so the first line with each unit is enough.
            if units_in(line).filter(|unit| seen.insert(*unit)).count() == 0 {
                continue;
            }
            let own = engines[0].in_own_symbols(&text, &x.request);
            for (unit, button) in &buttons {
                let other = with_unit(&own, unit, button, &spellings);
                if other.is_some_and(|t| first_answer(&engines[0], &t, &x.request) == *same) {
                    issues.push(format!("{code} {own}: {unit} stays, not {}", button[1]));
                }
            }
            let actual = first_answer(&engines[0], &own, &x.request);
            if actual != *same {
                issues.push(format!("{code} {own}: {actual}, not {same}"));
            }
            if !own.chars().all(|c| can_be_typed(c, &letters)) {
                issues.push(format!("{code} {own}: not everybody can type this"));
            }
        }
        // The user may use a different number format.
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

/// The text before the target and the target, if the line has one in the form of its language.
fn split_target<'a>(line: &'a str, form: &str) -> Option<(&'a str, &'a str)> {
    let (_, rest) = form.split_once("{a}")?;
    let (between, end) = rest.split_once("{b}")?;
    line.strip_suffix(end)?.rsplit_once(between)
}

/// Whether operators combine the amounts, as in the lines for all languages. A question in words is a phrase, and may have
/// more words than the engine needs.
fn is_calculation(text: &str) -> bool {
    [" + ", " - ", " * ", " / "]
        .iter()
        .any(|sign| text.contains(sign))
}

/// The words of a line in symbols that start with a letter.
fn units_in(line: &str) -> impl Iterator<Item = &str> {
    words(line)
        .into_iter()
        .filter(|word| word.starts_with(char::is_alphabetic))
}

/// The units and numbers of a text, such as `100km`.
fn words(text: &str) -> BTreeSet<&str> {
    text.split(|c: char| !(c.is_alphanumeric() || "°²³".contains(c)))
        .filter(|word| !word.is_empty())
        .collect()
}

/// The line without one pair of parentheses, for each pair that groups something. A function call needs its own.
fn without_a_group(line: &str) -> Vec<String> {
    let mut open = vec![];
    let mut texts = vec![];
    for (end, c) in line.char_indices() {
        if c == '(' {
            open.push(end);
        } else if c == ')' {
            let start = open.pop().unwrap();
            if !line[..start].ends_with(char::is_alphabetic) {
                let inside = &line[start + 1..end];
                texts.push([&line[..start], inside, &line[end + 1..]].concat());
            }
        }
    }
    texts
}

/// The line without a part that may be superfluous: a group, the target of a calculation, or a unit of a sum.
fn shorter(line: &str, form: &str) -> Vec<String> {
    let mut texts = without_a_group(line);
    if let Some((query, target)) = split_target(line, form) {
        if is_calculation(query) {
            texts.push(query.to_owned());
        }
        let parts = target.split('+').collect::<Vec<_>>();
        for left_out in 0..parts.len() {
            let mut rest = parts.clone();
            rest.remove(left_out);
            if !rest.is_empty() {
                let target = rest.join("+");
                texts.push(form.replace("{a}", query).replace("{b}", &target));
            }
        }
    }
    texts
}

/// An example is a model for other queries, so nobody should learn from it to type more than is needed.
#[test]
fn examples_are_the_shortest_text_for_their_answer() {
    let all = all_examples();
    let form = "{a} in {b}";
    let shared = lines("raw/shared_examples.txt");
    let chunks = shared.chunks(shared.len().div_ceil(8));
    let mut failures = pool::map(chunks, 8, |chunk| {
        let e = engine(&["en"], "en");
        let mut issues = vec![];
        for (_, line) in chunk {
            // The lines for the country differ only in the currency.
            let texts = all
                .iter()
                .filter_map(|x| {
                    let point = x.request.locale.decimal_separator;
                    Some((written(line, form, point, x.currency)?, &x.request))
                })
                .collect::<Vec<_>>();
            let (first, _) = &texts[0];
            if let Some((query, target)) = split_target(first, form)
                && is_calculation(query)
                && words(target).is_subset(&words(query))
            {
                issues.push(format!("{line}: the target converts nothing"));
            }
            for (index, text) in shorter(first, form).iter().enumerate() {
                let is_same = texts.iter().all(|(line, r)| {
                    let short = &shorter(line, form)[index];
                    first_answer(&e, short, r) == first_answer(&e, line, r)
                });
                if is_same {
                    issues.push(format!("{line}: {text} is enough"));
                }
            }
        }
        issues
    });
    failures.extend(pool::map(&all, 8, |x| {
        let e = engine(&[&x.code], "en");
        let point = x.request.locale.decimal_separator;
        let mut issues = vec![];
        for (_, line) in &x.worded {
            let line = with_separator(line, point);
            let answer = first_answer(&e, &line, &x.request);
            for text in shorter(&line, &x.target) {
                if first_answer(&e, &text, &x.request) == answer {
                    issues.push(format!("{} {line}: {text} is enough", x.code));
                }
            }
        }
        issues
    }));
    assert_eq!(failures.concat(), Vec::<String>::new());
}

/// Each of these characters is replaced separately, while the others stay. If all that people
/// type for a button means something else, the examples have another spelling that they can type, with the same meaning.
#[test]
fn typed_buttons_mean_the_same() {
    let failures = pool::map(all_examples(), 8, |x| {
        let e = engine(&[&x.code], "en");
        let own = blocks(&x.code);
        let answer = |query: &str| first_answer(&e, query, &x.request);
        let row = e.answer("", &x.request).buttons;
        let mut issues = vec![];
        for button in row.iter().map(|b| b.text.as_str()) {
            let query = format!("5 {button}");
            let same = answer(&query);
            for (sign, plain) in TYPED_SIGNS {
                let other = query.replace(sign, plain);
                if other != query && answer(&other) != same {
                    issues.push(format!("{} {query}: not {other}", x.code));
                }
            }
            let by_hand = typed(&query);
            if by_hand != query && answer(&by_hand) != same {
                let example = e.in_own_symbols(&query, &x.request);
                let is_typed = example.chars().all(|c| can_be_typed(c, &own));
                if !is_typed || answer(&example) != same {
                    issues.push(format!("{} {query}: {by_hand}, then {example}", x.code));
                }
            }
        }
        issues
    });
    assert_eq!(failures.concat(), Vec::<String>::new());
}
