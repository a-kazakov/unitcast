#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
#[path = "support/batches.rs"]
mod batches;
mod support;
use std::collections::{BTreeMap, BTreeSet};
use support::{request_without_buttons as request, *};
use unitcast::{Engine, Request};
use unitcast_catalog::language_codes;

/// A word that an instruction gives to a model has to be readable in a formula.
#[test]
fn the_words_of_a_formula_are_readable_in_every_language() {
    let codes = language_codes().collect::<Vec<_>>();
    let words = engine(&["en"], "en").formula_words(&request("en"));
    let english = words.units.into_iter().map(|unit| unit.symbol);
    let english = english.collect::<BTreeSet<_>>();
    batches::run(&codes, 8, |codes| {
        codes.iter().for_each(|code| check_words(code, &english))
    });
}

fn check_words(code: &str, english: &BTreeSet<String>) {
    let (e, r) = (engine(&[code], code), request(code));
    let words = e.formula_words(&r);
    assert_eq!(words.months.len(), 12, "{code}");
    let (today, now) = (&words.today, &words.now);
    let month = words.months.get(5).unwrap();
    for formula in [
        format!("{month} 1 - {today} → h"),
        format!("{today} - 2015-10-21 → h"),
        format!("{now} → Nairobi"),
        "20:00 Madrid → Beijing".to_owned(),
        "(90 EUR + 10%) / 3 → USD".to_owned(),
    ] {
        let error = e.answer(&formula, &r).error;
        assert!(error.is_none(), "{code}: {formula}: {error:?}");
        let foreign = e.foreign_numbers(&formula, &formula, &r);
        assert!(foreign.is_empty(), "{code}: {formula}: {foreign:?}");
    }
    // The number in the name of a unit is a number of the formula.
    assert_eq!(e.foreign_numbers("7", "7 L/100 km", &r), ["100"], "{code}");
    // A subscript belongs to the name.
    for (phrase, formula, foreign) in [
        ("40 m/s^2", "40 m/s^2 → g₀", &[][..]),
        ("7 g₀", "7 g₀ → m/s^2", &[]),
        ("7 g₀", "7 g₀ * 0", &["0"]),
    ] {
        let found = e.foreign_numbers(phrase, formula, &r);
        assert_eq!(found, foreign, "{code}: {phrase}: {formula}");
    }
    // Each language reads its own symbols, and some of those that are the same everywhere.
    let turn = language_codes().position(|c| c == code).unwrap();
    for (index, unit) in words.units.iter().enumerate() {
        if code != "en" && english.contains(&unit.symbol) && index % 8 != turn % 8 {
            continue;
        }
        let error = e.answer(&format!("2 {}", unit.symbol), &r).error;
        assert!(error.is_none(), "{code}: {unit:?}: {error:?}");
    }
}

/// The languages differ, and their units are the same.
#[test]
fn the_units_of_a_formula_have_the_names_of_the_active_languages() {
    let words = |active: &[&str]| engine(active, active[0]).formula_words(&request(active[0]));
    let names = |active: &[&str], key: &str| {
        let words = words(active);
        let unit = words.units.into_iter().find(|u| u.key == key).unwrap();
        (unit.symbol, unit.names)
    };
    for (active, expected) in [
        (&["it"][..], vec!["chilometri"]),
        (&["ko"], vec!["킬로미터"]),
        (&["sw", "fi"], vec!["kilomita", "kilometriä"]),
    ] {
        let expected = expected.into_iter().map(str::to_owned).collect();
        assert_eq!(names(active, "kilometer"), ("km".to_owned(), expected));
    }
    let keys = |code: &str| {
        words(&[code])
            .units
            .into_iter()
            .map(|u| u.key)
            .collect::<Vec<_>>()
    };
    assert!(keys("it").len() > 100);
    assert!(!keys("it").contains(&"EUR".to_owned()));
}

/// A line with `=` has a right formula, a wrong one and what the wrong one has that the phrases below lack. The same
/// phrase follows in each language: `language | phrase`.
#[test]
fn numbers_that_are_not_in_the_phrase() {
    let mut engines = BTreeMap::new();
    let mut wrong = vec![];
    let mut formulas = vec![];
    let mut rows = BTreeMap::new();
    for line in include_str!("fixtures/formula_numbers.txt").lines() {
        if let Some(line) = line.strip_prefix("= ") {
            formulas = line.split(" | ").collect::<Vec<_>>();
            continue;
        }
        let (code, phrase) = line.split_once(" | ").unwrap();
        let &[right, other, expected] = formulas.as_slice() else {
            panic!("{line}")
        };
        *rows.entry(code).or_insert(0) += 1;
        let e = engines.entry(code).or_insert_with(|| engine_of(code));
        let r = request(code);
        for (formula, expected) in [(right, ""), (other, expected)] {
            let error = e.answer(formula, &r).error;
            let foreign = e.foreign_numbers(phrase, formula, &r).join(" ");
            if error.is_some() || foreign != expected {
                wrong.push(format!("{line}: {formula} -> {foreign} {error:?}"));
            }
        }
    }
    assert!(wrong.is_empty(), "{}", wrong.join("\n"));
    assert!(rows.values().all(|n| *n == 11), "{rows:?}");
}

/// The engine of a user with this language and English.
fn engine_of(code: &str) -> std::sync::Arc<Engine> {
    let active = if code == "en" {
        vec!["en"]
    } else {
        vec![code, "en"]
    };
    engine(&active, code)
}

/// `(phrase, formula, what the formula states and the phrase does not)`
///
/// Here are the spellings that differ between languages, all in English. `formula_numbers.txt` has what is common to
/// them, with the same phrases for each language.
fn check(rows: &[(&str, &str, &str)]) {
    let (e, r) = (engine_of("en"), request("en"));
    let mut wrong = vec![];
    for (phrase, formula, expected) in rows {
        let error = e.answer(formula, &r).error;
        let foreign = e.foreign_numbers(phrase, formula, &r).join(" ");
        if error.is_some() || foreign != *expected {
            wrong.push(format!("{phrase}: {formula} -> {foreign} {error:?}"));
        }
    }
    assert!(wrong.is_empty(), "{}", wrong.join("\n"));
}

#[test]
fn dates_and_times_that_are_not_in_the_phrase() {
    check(&[
        (
            "my friend at UTC+00:00 wants 9am paris time",
            "09:00 Paris → UTC+00:00",
            "",
        ),
        (
            "my friend at UTC+00:00 wants 9am paris time",
            "00:00 Paris → UTC+00:00",
            "00:00 Paris",
        ),
        (
            "my flight is at 9am london, local time at UTC+3 plus 2 hours",
            "09:00 London + 2 h → UTC+3",
            "",
        ),
        ("born 12 may 85", "today - 1985-05-12 → yr", "1985-05-12"),
        ("from 8:30 to 5:15pm", "17:15 - 8:30 → h", ""),
        ("from 8:30 to 5:15pm", "17:45 - 8:30 → h", "17:45"),
        (
            "at 9 in the evening in rome",
            "21:00 Rome → Tokyo",
            "21:00 Rome",
        ),
        ("at 3 am in london", "15:00 London → Tokyo", "15:00 London"),
        ("at 9 o'clock in rome", "21:00 Rome → Tokyo", "21:00 Rome"),
        ("9 am in new york", "9:00 AM New York → London", ""),
        (
            "9 am in new york",
            "2026-03-20 09:00 New York → London",
            "2026-03-20 09:00 New York",
        ),
        (
            "20 march 2026 at 9 am in new york",
            "2026-03-20 09:00 New York → London",
            "",
        ),
        (
            "9 am in new york",
            "yesterday 09:00 New York → London",
            "yesterday 09:00 New York",
        ),
        ("at 12:30 pm in london", "12:30 London → Tokyo", ""),
        (
            "at 12:30 pm in london",
            "00:30 London → Tokyo",
            "00:30 London",
        ),
        (
            "the train at 3:30 p.m., i think",
            "15:30 London → Tokyo",
            "",
        ),
        (
            "the train at 3:30 p.m., i think",
            "3:30 London → Tokyo",
            "3:30 London",
        ),
        (
            "my flight at 9am in london",
            "noon London → Tokyo",
            "noon London",
        ),
        (
            "my flight at 9am in london",
            "three pm London → Tokyo",
            "three pm London",
        ),
        (
            "my flight is march 20 2026 at 9 am in new york",
            "2026-12-30 09:00 New York → London",
            "2026-12-30 09:00 New York",
        ),
        (
            "march 20 2026 at 9 am in new york for 2 hours",
            "2002-03-20 09:00 New York → London",
            "2002-03-20 09:00 New York",
        ),
        (
            "my train is at 3:30 PM,what time is that in london",
            "15:30 New York → London",
            "",
        ),
        (
            "my flight is march 20 2026 at 9 am in new york",
            "tomorrow 09:00 New York → London",
            "tomorrow 09:00 New York",
        ),
        (
            "9 am in london for a friend at UTC+3",
            "09:00 London → UTC+3",
            "",
        ),
        (
            "asleep from 11pm to 6:30am",
            "2026-12-30 06:30 Rome",
            "2026-12-30 06:30 Rome",
        ),
        ("what is the date", "today + 1 wk", "1"),
        ("5 and 200 miles", "5200 mi", "5200"),
        ("7 of 35", "7 / 35 * 100", "100"),
        ("in london at 12:30", "0:30 London → Tokyo", "0:30 London"),
        ("in rome at 10:20", "10:20:30 Rome → Tokyo", "10:20:30 Rome"),
        (
            "3 hours after 03:00 in london",
            "15:00 London + 3 h → Tokyo",
            "15:00 London",
        ),
        (
            "tomorrow at 9 am in new york",
            "tomorrow 09:00 New York → London",
            "",
        ),
        ("what time is it in rome", "now → Rome", ""),
        ("what time is it in rome", "12:00 Rome", "12:00 Rome"),
        ("asleep from 11pm to 6:30am", "from 23:00 to 6:30 → h", ""),
        ("born in may", "May 12 - today", "May 12"),
    ]);
}

/// The user of another home, or of another moment, has written the same zones.
#[test]
fn only_a_written_zone_is_in_the_phrase() {
    let e = engine_of("en");
    let mut wrong = vec![];
    for (home, now, phrase, formula, expected) in [
        (
            "Etc/GMT-3",
            NOW,
            "9am UTC+05:30",
            "09:00 UTC+03:00 → London",
            "09:00 UTC+03:00",
        ),
        (
            "Etc/GMT-3",
            NOW,
            "9am UTC+05:30",
            "09:00 UTC+05:30 → London",
            "",
        ),
        (
            "Etc/GMT-3",
            NOW,
            "9am in utc+3",
            "09:00 UTC+03:00 → London",
            "",
        ),
        ("Etc/GMT-3", NOW, "9am here", "09:00 → London", ""),
        (
            "Etc/GMT-3",
            NOW,
            "9am paris",
            "09:00 Paris → UTC+03:00",
            "09:00 Paris → UTC+03:00",
        ),
        (
            "Etc/UTC",
            NOW,
            "9am UTC+05:30",
            "09:00 UTC+00:00 → London",
            "09:00 UTC+00:00",
        ),
        ("Etc/UTC", NOW, "9am UTC+05:30", "09:00 → London", ""),
        (
            "America/Los_Angeles",
            REPEATED,
            FRIEND,
            "09:00 Paris → UTC+05:30",
            "",
        ),
        (
            "America/Los_Angeles",
            REPEATED,
            FRIEND,
            "05:30 Paris → London",
            "05:30 Paris",
        ),
    ] {
        let mut r = request("en");
        (r.zone, r.now) = (home.to_owned(), now.parse().unwrap());
        let error = e.answer(formula, &r).error;
        let foreign = e.foreign_numbers(phrase, formula, &r).join(" ");
        if error.is_some() || foreign != expected {
            wrong.push(format!(
                "{home}: {phrase}: {formula} -> {foreign} {error:?}"
            ));
        }
    }
    assert!(wrong.is_empty(), "{}", wrong.join("\n"));
}
const NOW: &str = "2026-12-30T05:36:00Z";
/// The second time this hour occurs in Los Angeles on this day.
const REPEATED: &str = "2026-11-01T09:30:00Z";
const FRIEND: &str = "my friend at UTC+05:30 wants 9am paris time";

/// Numbers with a hyphen between their words.
#[test]
fn hyphens_join_the_words_of_a_number() {
    for (code, text, same) in [
        ("ca", "mig-milió d'euros", "500000 EUR"),
        ("de", "eine halbe-Million Euro", "500000 EUR"),
        ("en", "half-million euros", "500000 EUR"),
        ("es", "medio-millón de euros", "500000 EUR"),
        ("fr", "demi-million d'euros", "500000 EUR"),
        ("it", "mezzo-milione di euro", "500000 EUR"),
        ("nl", "half-miljoen euro", "500000 EUR"),
        ("pt", "meio-milhão de euros", "500000 EUR"),
        // The numerator of the fraction is a word.
        ("ca", "sis-i-un-mig euros", "6.5 EUR"),
        ("de", "sechs-und-ein-halb Euro", "6.5 EUR"),
        ("en", "six-and-one-half euros", "6.5 EUR"),
        ("es", "seis-y-un-medio euros", "6.5 EUR"),
        ("fr", "six-et-un-demi euros", "6.5 EUR"),
        ("it", "sei-e-un-mezzo euro", "6.5 EUR"),
        ("nl", "zes-en-een-half euro", "6.5 EUR"),
        ("pt", "seis-e-um-meio euros", "6.5 EUR"),
        // An article before the fraction, or the word for one.
        ("ca", "un-mig euro", "0.5 EUR"),
        ("de", "ein-halb Euro", "0.5 EUR"),
        ("en", "a-half euro", "0.5 EUR"),
        ("es", "un-medio euro", "0.5 EUR"),
        ("fr", "un-demi euro", "0.5 EUR"),
        ("it", "un-mezzo euro", "0.5 EUR"),
        ("nl", "een-half euro", "0.5 EUR"),
        ("pt", "um-meio euro", "0.5 EUR"),
        // Digits after the decimal mark.
        ("ca", "tres-coma-quatre-set euros", "3.47 EUR"),
        ("de", "drei-Komma-vier-sieben Euro", "3.47 EUR"),
        ("en", "three-point-four-seven euros", "3.47 EUR"),
        ("es", "tres-coma-cuatro-siete euros", "3.47 EUR"),
        ("fr", "trois-virgule-quatre-sept euros", "3.47 EUR"),
        ("it", "tre-virgola-quattro-sette euro", "3.47 EUR"),
        ("nl", "drie-komma-vier-zeven euro", "3.47 EUR"),
        ("pt", "três-vírgula-quatro-sete euros", "3.47 EUR"),
        // A number that has a hyphen in the data.
        ("ca", "huit-cents euros", "800 EUR"),
        ("fr", "quatre-vingt-dix euros", "90 EUR"),
    ] {
        let english = engine(&["en"], "en").answer(&format!("{same} * 1"), &request("en"));
        let expected = english.answers.first().map(|a| a.label.clone());
        assert!(expected.is_some(), "{same}");
        let (e, r) = (engine(&[code, "en"], code), request("en"));
        let whole = same.split(['.', ' ']).next().unwrap();
        // Every sign that is read as a hyphen.
        for sign in ["-", "‐", "‑", "–", "−", "－"] {
            let text = text.replace('-', sign);
            let answer = e.answer(&format!("{text} * 1"), &r);
            let value = answer.answers.first().map(|a| a.label.clone());
            assert_eq!(value, expected, "{code}: {text}");
            assert!(
                e.foreign_numbers(&text, same, &r).is_empty(),
                "{code}: {text}"
            );
            if same.contains('.') && whole != "0" {
                let foreign = e.foreign_numbers(&text, &format!("{whole} EUR"), &r);
                assert_eq!(foreign, [whole], "{code}: {text}");
            }
        }
    }
    // Between two numbers the sign keeps its meaning.
    for (code, text) in [
        ("ca", "deu-cinc"),
        ("de", "zehn-fünf"),
        ("en", "ten-five"),
        ("es", "diez-cinco"),
        ("fr", "dix-cinq"),
        ("it", "dieci-cinque"),
        ("nl", "tien-vijf"),
        ("pt", "dez-cinco"),
    ] {
        let answer = engine(&[code], code).answer(text, &request(code));
        assert!(
            answer.answers.iter().any(|a| a.label == "5"),
            "{code}: {text}"
        );
    }
}

/// A part of a number is another number.
#[test]
fn parts_of_numbers_are_not_in_the_phrase() {
    check(&[
        ("a half-million dollars", "500000 USD", ""),
        ("a half-million dollars", "1000000 USD", "1000000"),
        ("six and one half miles", "6.5 mi → km", ""),
        ("six and one half miles", "6 mi → km", "6"),
        ("six and-one half miles", "6.5 mi → km", ""),
        ("six and-one half miles", "6 mi → km", "6"),
        ("six-and-one-half miles", "6.5 mi → km", ""),
        ("six-and-one-half miles", "6 mi → km", "6"),
        ("six and a-half miles", "6.5 mi → km", ""),
        ("six and a-half miles", "6 mi → km", "6"),
        (
            "the prize is a half-million, what is 8 percent of it",
            "8% * 500000",
            "",
        ),
        (
            "the prize is a half-million, what is 8 percent of it",
            "8% * 1000000",
            "1000000",
        ),
        (
            "my car uses 7 liters per 10 km, how much for 350 km",
            "7 L/100 km * 350 km",
            "100",
        ),
        ("it was -5 °C yesterday and 8 °C today", "8 °C - 5 °C", "5"),
        ("it was -5 °C yesterday and 8 °C today", "8 °C + 5 °C", "5"),
        (
            "it was -5 °C yesterday and 8 °C today",
            "8 °C - (-5 °C)",
            "",
        ),
        ("i bought 3 pounds and 4 ounces", "¾ lb → g", "¾"),
        // The check takes the reading that can be calculated, as the answer does.
        (
            "a field of 9 m^2 and 4 m beside it",
            "9 m^2 + 4 m",
            "9 m 2 4 m",
        ),
        ("salary is 120k dollars", "120000 USD → EUR", ""),
        ("salary is 120k dollars", "120 USD → EUR", "120"),
        (".5 pounds", "0.5 lb → g", ""),
        (".5 pounds", "5 lb → g", "5"),
        ("~.5 pounds", "5 lb → g", "5"),
        ("at 8:30", "30 min → s", "30"),
        ("12 out of 10, what percentage is that", "12 / 10 → %", ""),
        ("12 out of 10, what percentage is that", "1.2%", "1.2"),
        ("(3 + 4) km", "7 km", "7"),
        ("the 120k and then 120 dollars", "120 USD → EUR", ""),
        ("i have $2.5M in savings", "2500000 USD → EUR", ""),
        ("i have $2.5M in savings", "2.5 USD → EUR", "2.5"),
        ("half a million dollars in savings", "500000 USD → EUR", ""),
        ("a half-million dollars", "1000000 USD", "1000000"),
        ("a half-million dollars", "500000 USD", ""),
        ("two-and-a-half pounds", "2.5 lb → g", ""),
        ("two-and-a-half pounds", "2 lb → g", "2"),
        (
            "a fee of two and a half percent, of 100 euros",
            "2.5% * 100 EUR",
            "",
        ),
        ("it was -5 outside", "-5 °C → °F", ""),
        ("a change of -5% on 80 euros", "5% * 80 EUR", "5"),
        (
            "i paid 5 dollars a kilogram, price per 100 grams",
            "5 USD/kg → USD/100 g",
            "",
        ),
        (
            "7 litres per 100 km, and for 250 km",
            "7 L/100 km * 250 km",
            "",
        ),
        ("write 255 in base 2 please", "255 → base 2", ""),
        ("write 255 in base 2 please", "255 → base 8", "255 → base 8"),
        ("7 of 35", "7/35 → %", "7/35"),
        ("7 of 30", "7/35 → %", "7/35"),
        ("the version 1.2.3.4 has 5 km", "1.2 km", "1.2"),
        ("7 L/100 km", "100 km", ""),
        ("rent for 5 months", "5 * 30", "30"),
        ("1/2 pound", "0.5 lb → g", ""),
        ("1/2 pound", "2 lb → g", "2"),
        ("3.75 pounds", "75 lb → g", "75"),
        ("12,500 miles", "500 mi → km", "500"),
        ("half of 80", "40", "40"),
        ("24 pencils and 17 broken ones", "24 + -17", "-17"),
        ("24 pencils minus 17 broken ones", "24 - 17", "17"),
    ]);
}

/// A formula without an answer fails the other check, and a phrase may be any text.
#[test]
fn a_phrase_may_be_anything() {
    let (e, r) = (engine(&["en"], "en"), request("en"));
    assert!(e.foreign_numbers("5 miles", "REFUSE", &r).is_empty());
    for phrase in ["", " ", "🪐", "１２ 三 ٣", "1".repeat(5000).as_str()] {
        assert_eq!(e.foreign_numbers(phrase, "7 mi", &r), ["7"]);
    }
    assert_eq!(e.foreign_numbers(&"7km+".repeat(500), "7 mi", &r), [""; 0]);
}

/// `language | phrase | right formulas | recorded output of a model | what becomes of it`
///
/// The instruction was finished before these phrases were written. The test keeps everything around a model the same,
/// which is what the user sees after each output. The user has the language of the phrase and English.
#[test]
fn recorded_formulas_of_a_model() {
    let rows = include_str!("fixtures/phrases.txt")
        .lines()
        .collect::<Vec<_>>();
    let mut engines = BTreeMap::new();
    let mut changed = vec![];
    for row in &rows {
        let parts = row.split(" | ").collect::<Vec<_>>();
        let &[code, phrase, expected, output, outcome] = parts.as_slice() else {
            panic!("{row}")
        };
        let e = engines.entry(code).or_insert_with(|| engine_of(code));
        let found = outcome_of(e, &request(code), phrase, expected, output);
        if found != outcome {
            changed.push(format!("{row} -> {found}"));
        }
    }
    assert!(changed.is_empty(), "{}", changed.join("\n"));
    assert_eq!((rows.len(), engines.len()), (100, 15));
}

fn outcome_of(e: &Engine, r: &Request, phrase: &str, expected: &str, output: &str) -> &'static str {
    let has_answer = expected != "REFUSE";
    let refusal = |kind| if has_answer { kind } else { "right" };
    if output == "REFUSE" {
        return refusal("refused");
    }
    if !e.foreign_numbers(phrase, output, r).is_empty() {
        return refusal("foreign number");
    }
    let answers = e.answer(output, r).answers;
    if answers.is_empty() {
        return refusal("no answer");
    }
    // The same amount may be in another unit that the engine offers too.
    let is_right = has_answer
        && expected.split(" ; ").any(|formula| {
            let right = e.answer(formula, r).answers;
            assert!(!right.is_empty(), "{formula}");
            right
                .iter()
                .any(|a| answers.iter().any(|b| a.label == b.label))
        });
    if is_right { "right" } else { "another answer" }
}

/// Some languages use a single word for a group of two, three or five people.
#[test]
fn numbers_of_people_are_numbers() {
    let mut wrong = vec![];
    for (code, word, number) in [
        ("as", "দুজন", 2),
        ("be", "пяцёра", 5),
        ("bg", "петима", 5),
        ("bn", "পাঁচজন", 5),
        ("bs", "petero", 5),
        ("bs", "петоро", 5),
        ("cs", "patero", 5),
        ("de", "fünft", 5),
        ("et", "viiekesi", 5),
        ("fi", "viidestään", 5),
        ("hr", "petero", 5),
        ("hu", "hárman", 3),
        ("hy", "երկուսով", 2),
        ("id", "berlima", 5),
        ("ja", "ふたり", 2),
        ("kk", "бесеу", 5),
        ("kn", "ಐವರು", 5),
        ("ko", "다섯이서", 5),
        ("ky", "бешөө", 5),
        ("lt", "penkiese", 5),
        ("lv", "piecatā", 5),
        ("mk", "петмина", 5),
        ("ml", "അഞ്ചുപേർ", 5),
        ("mn", "тавуулаа", 5),
        ("mr", "दोघे", 2),
        ("ms", "berlima", 5),
        ("ne", "छजना", 6),
        ("nl", "vijven", 5),
        ("or", "ପାଞ୍ଚଜଣ", 5),
        ("pl", "pięcioro", 5),
        ("ru", "пятерых", 5),
        ("sk", "piati", 5),
        ("sl", "petero", 5),
        ("sr", "петоро", 5),
        ("sr", "petoro", 5),
        ("sw", "watano", 5),
        ("ta", "ஐவர்", 5),
        ("te", "ఐదుగురు", 5),
        ("uk", "пʼятеро", 5),
        ("uz", "beshov", 5),
        ("uz", "бешов", 5),
        ("zh", "俩", 2),
        ("zh", "倆", 2),
        ("zu", "abayisithupha", 6),
    ] {
        let (e, r) = (engine(&[code], code), request(code));
        let foreign =
            e.foreign_numbers(&format!("300 EUR, {word}"), &format!("300 / {number}"), &r);
        if !foreign.is_empty() {
            wrong.push(format!("{code}: {word} -> {foreign:?}"));
        }
    }
    assert!(wrong.is_empty(), "{}", wrong.join("\n"));
}
