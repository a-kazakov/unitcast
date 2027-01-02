#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use std::collections::BTreeSet;
use support::*;
use unitcast::*;

fn liked(entries: &[(&str, f64)]) -> Request {
    let mut r = request("en");
    let rows: Vec<_> = entries
        .iter()
        .map(|(key, score)| format!("{score}\t{}\t{key}", r.now.as_millisecond()))
        .collect();
    r.favourites = Scores::decode(&rows.join("\n"));
    r
}

fn keys(e: &Engine, text: &str, r: &Request) -> Vec<String> {
    e.answer(text, r)
        .buttons
        .into_iter()
        .map(|button| button.key)
        .collect()
}

#[test]
fn starters_and_edits() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    let us = keys(&e, "", &r);
    assert_eq!(
        us,
        [
            "USD",
            "EUR",
            "mile",
            "kilometer",
            "pound",
            "kilogram",
            "fahrenheit",
            "celsius",
            "foot",
            "meter",
            "inch",
            "centimeter",
            "ounce",
            "gram",
            "gallon",
            "liter",
            "mile/hour",
            "hour",
            "minute",
            "JPY",
            "yard",
            "kilometer/hour",
            "milliliter"
        ]
    );
    r.locale.region = "DE".into();
    assert_eq!(keys(&e, "", &r)[2], "kilometer");
    let ignored = liked(&[("@Europe/Paris", 9.), ("~thousand", 9.), ("no-unit", 9.)]);
    assert_eq!(keys(&e, "", &ignored), us);
    for (uses, rank) in [(0., 9), (1., 2), (1.5, 1), (3., 0)] {
        assert_eq!(keys(&e, "", &liked(&[("meter", uses)]))[rank], "meter");
    }
    let habits = liked(&[("CHF", 9.), ("nautical-mile", 8.)]);
    let mut best = vec!["CHF".into(), "nautical-mile".into()];
    best.extend(us);
    best.truncate(24);
    for text in [
        "",
        "5",
        "50",
        "50.",
        "50.5",
        "1,000",
        "1/2",
        "5 thousand",
        "2 + 3",
        "5 km + 3",
    ] {
        assert_eq!(keys(&e, text, &habits), best, "{text}");
    }
    assert_eq!(keys(&e, "50 kilom", &habits), best);
}

#[test]
fn an_unfinished_text_has_the_units_of_the_amount_before_the_rest() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (amount, rest) in [
        ("20 deg", &["i", "in", "to", "converted to", "+"][..]),
        ("5 km", &["in", "to", "t", "foo bar"]),
        ("100 USD", &["in", "to", "*"]),
        ("30 mpg", &["in", "to"]),
        ("(3 m)^2", &["to"]),
    ] {
        let targets = keys(&e, amount, &r);
        assert!(!targets.is_empty(), "{amount}");
        for rest in rest {
            let text = format!("{amount} {rest}");
            assert_eq!(keys(&e, &text, &r), targets, "{text}");
        }
        for button in e.answer(&format!("{amount} to"), &r).buttons {
            let full = format!("{amount} to {}", button.text);
            let after = e.answer(&full, &r);
            assert_eq!(after.answers[0].key, Some(button.key), "{full}");
        }
    }
    // The target is there, and it is not a conversion word after another one.
    for text in ["5 km in mi", "30 cm to in"] {
        assert!(keys(&e, text, &r).is_empty(), "{text}");
    }
}

#[test]
fn a_target_that_does_not_fit_yet_leaves_the_buttons_as_they_are() {
    // The first letters of a target are often a unit of another kind.
    for (code, before, rest) in [
        ("en", "3 mi", " to g"),
        ("en", "2 gal", " in k"),
        ("en", "40 EUR", " to m"),
        ("en", "6 h", " to k"),
        ("en", "8 MB", " to s"),
        ("en", "3 mi", " + 2 gal"),
        ("en", "3 mi", " + 2 gal in k"),
        ("de", "3 km", " in l"),
        ("es", "3 km", " en l"),
        ("ar", "3 كم", " إلى ل"),
        ("ko", "3km", "를 파"),
        ("ja", "3km", "をポ"),
        // The parser marks the amount here, and not the letter that does not fit.
        ("en", "7 L", " to UK q"),
        ("de", "7 L", " entsprechen US p"),
        ("es", "7 L", " equivale a US q"),
        ("ja", "7 L", "から US p"),
    ] {
        let e = engine(&[code], code);
        let r = request(code);
        let row = keys(&e, before, &r);
        assert!(!row.is_empty(), "{before}");
        assert_eq!(
            keys(&e, &format!("{before}{rest}"), &r),
            row,
            "{before}{rest}"
        );
    }
    // No arrow is needed after a conversion word, whatever follows it.
    let e = engine(&["en"], "en");
    let row = |text| e.answer(text, &request("en")).buttons;
    assert_eq!(row("7 mi * 2 to g"), row("7 mi * 2 to"));
    // The arrow points in the direction in which the text is read.
    for (code, product, arrow) in [("de", "3 km * 2", "→ "), ("ar", "3 كم * 2", "← ")] {
        let row = engine(&[code], code)
            .answer(product, &request(code))
            .buttons;
        let arrows = row.iter().filter(|b| b.text.starts_with(arrow)).count();
        assert!(arrows > 0 && arrows == row.len(), "{row:?}");
    }
}

#[test]
fn a_text_has_the_same_buttons_however_it_arrives() {
    let r = request("en");
    let row = |e: &Engine, text: &str| e.answer(text, &r).buttons;
    let typed = engine(&["en"], "en");
    for text in [
        "20 deg in",
        "5 km + 3 mi to",
        "100 USD in EUR",
        "9 am to 5 pm",
    ] {
        let steps: Vec<_> = text
            .char_indices()
            .map(|(i, c)| &text[..i + c.len_utf8()])
            .map(|part| (part, row(&typed, part)))
            .collect();
        assert_eq!(
            row(&engine(&["en"], "en"), text),
            row(&typed, text),
            "{text}"
        );
        for (part, buttons) in steps.iter().rev() {
            assert_eq!(&row(&typed, part), buttons, "{part}");
        }
    }
}

#[test]
fn the_form_of_a_calculation_does_not_change_the_buttons() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for amount in [
        "5 km", "750 ml", "30°", "100 USD", "60 mph", "3 m^2", "30 mpg",
    ] {
        let row = keys(&e, amount, &r).into_iter().collect::<BTreeSet<_>>();
        for text in [
            format!("{amount} * 2"),
            format!("2 * {amount}"),
            format!("({amount}) * 2"),
        ] {
            let other = keys(&e, &text, &r).into_iter().collect::<BTreeSet<_>>();
            assert_eq!(other, row, "{text}");
        }
    }
}

#[test]
fn targets_follow_answers_without_changing_the_amount() {
    let e = engine(&["en"], "en");
    let habits = liked(&[("CHF", 9.), ("nautical-mile", 8.)]);
    for (text, first) in [
        ("50 CHF", &["USD", "EUR", "JPY"][..]),
        ("$50", &["CHF", "EUR", "JPY"][..]),
        ("5 km", &["nautical-mile", "mile"][..]),
        ("5 km + 3 mi", &["nautical-mile"][..]),
        ("5 bar", &["pound-force/inch^2", "atmosphere"][..]),
        ("2 * 5 km", &["nautical-mile"][..]),
    ] {
        let row = keys(&e, text, &habits);
        assert_eq!(&row[..first.len()], first, "{text}");
    }
    for (text, own) in [("50 CHF", "CHF"), ("5 km + 3 mi", "kilometer")] {
        assert!(!keys(&e, text, &habits).iter().any(|s| s == own));
    }
    for text in ["50 CHF in USD", "now"] {
        assert!(keys(&e, text, &habits).is_empty(), "{text}");
    }
    for text in ["5 GB", "60 mph", "3 h", "200 kWh", "1 acre", "20 °C"] {
        assert!(!keys(&e, text, &habits).is_empty(), "{text}");
    }
    let heights = liked(&[
        ("foot+inch", 4.),
        ("foot", 3.),
        ("inch", 2.),
        ("centimeter", 1.),
    ]);
    assert_eq!(&keys(&e, "176 cm", &heights)[..2], ["foot", "inch"]);
    assert_eq!(keys(&e, "", &heights)[0], "foot");
    let r = request("en");
    assert_eq!(keys(&e, "5 cm", &r)[0], "inch");
    for text in [
        "750 ml * 12",
        "(3 m)^2",
        "17:00 - 8:20",
        "10 kg / 4",
        "5 km + 3 mi",
    ] {
        let before = e.answer(text, &r);
        for button in before.buttons {
            let full = format!("{text} {}", button.text);
            let after = e.answer(&full, &r);
            let main = after.answers.first().unwrap();
            assert_eq!(main.key.as_ref(), Some(&button.key), "{full}");
            if let Some(old) = before.answers.iter().find(|old| old.key == main.key) {
                assert!(main.text.starts_with(&old.text), "{full}");
            }
        }
    }
}

#[test]
fn a_button_types_the_right_unit() {
    let e = engine(&["en"], "en");
    for (key, word) in [
        ("CAD", "CAD"),
        ("inch", "in"),
        ("mile", "mi"),
        ("kilometer", "km"),
        ("pound", "lb"),
        ("fahrenheit", "°F"),
        ("mile/hour", "mph"),
        ("meter^2", "m²"),
        ("USD/hour", "USD/h"),
        ("nanometer", "nm"),
    ] {
        let row = e.answer("", &liked(&[(key, 9.)])).buttons;
        assert_eq!(
            row.iter().find(|b| b.key == key).unwrap().text,
            word,
            "{key}"
        );
    }
    for (fav, key, word) in [
        ("nautical-mile", "nanometer", "nanometers"),
        ("fluid-ounce", "ounce", "oz avdp"),
    ] {
        let row = e.answer("", &liked(&[(fav, 5.), (key, 2.)])).buttons;
        assert_eq!(row.iter().find(|b| b.key == key).unwrap().text, word);
    }
    let r = liked(&[("/month", 5.)]);
    let button = e
        .answer("", &r)
        .buttons
        .into_iter()
        .find(|b| b.key == "/month")
        .unwrap();
    assert_eq!(
        e.answer(&format!("50 {}", button.text), &r).units,
        ["/month"]
    );
    for (amount, key) in [
        ("5 ft", "inch"),
        ("20 USD", "CAD"),
        ("20 lb", "ounce"),
        ("3 h", "minute"),
        ("20 mph", "kilometer/hour"),
        ("50 CAD/h", "USD/hour"),
        ("20 °C", "fahrenheit"),
    ] {
        let r = liked(&[(key, 9.)]);
        let row = e.answer(amount, &r).buttons;
        let button = row.iter().find(|b| b.key == key).unwrap();
        let full = format!("{amount} {}", button.text);
        assert_eq!(
            e.answer(&full, &r).answers.first().unwrap().key.as_deref(),
            Some(key),
            "{full}"
        );
    }
}

/// The order of the active languages decides, and the shown one only names
/// the answers, even if it is active too.
#[test]
fn buttons_are_in_the_first_language_of_the_queries() {
    let r = request("en");
    let catalog = unitcast_catalog::Catalog::load().unwrap();
    for ([a, b], outside, amount, source, target) in [
        (["de", "es"], "ar", "5 h", "hour", "minute"),
        (["ar", "ko"], "ja", "5 km", "kilometer", "meter"),
        (["ja", "en"], "de", "5 h", "hour", "minute"),
    ] {
        for active @ [first, second] in [[a, b], [b, a]] {
            let typed = catalog.language(first).unwrap();
            let other = catalog.language(second).unwrap();
            for shown in [first, second, outside] {
                let e = engine(&active, shown);
                for (text, key) in [("", source), (amount, target)] {
                    let place = unitcast_parser::UnitPlace::After(None);
                    let word = typed.symbol_of(key, place);
                    assert_ne!(word, other.symbol_of(key, place));
                    let row = e.answer(text, &r).buttons;
                    let button = row.iter().find(|b| b.key == key).unwrap();
                    assert_eq!(button.text, word, "{active:?} {shown} {text}");
                    let start = if text.is_empty() { "5" } else { text };
                    let full = format!("{start} {}", button.text);
                    assert_ne!(e.answer(&full, &r).answers, [], "{full}");
                }
                let line = e.answer(amount, &r).parsed.unwrap().text;
                assert_eq!(
                    line,
                    engine(&[shown], shown)
                        .answer(amount, &r)
                        .parsed
                        .unwrap()
                        .text
                );
            }
        }
    }
}

#[test]
fn shared_engine_keeps_each_readers_row() {
    let e = engine(&["en", "de"], "en");
    let mut german = liked(&[("meter", 5.), ("liter", 3.)]);
    german.locale = locale_of("de").unwrap();
    let mut american = liked(&[("USD", 4.), ("ounce", 1.)]);
    american.local.insert("USD".into());
    let expected = [&german, &american].map(|r| engine(&["en", "de"], "en").answer("", r).buttons);
    assert_ne!(expected[0], expected[1]);
    std::thread::scope(|scope| {
        for (r, want) in [&german, &american].into_iter().zip(&expected) {
            let shared = &e;
            scope.spawn(move || {
                for text in ["", "5", "500", "1/2", "50", ""] {
                    assert_eq!(&shared.answer(text, r).buttons, want, "{text}");
                }
            });
        }
    });
}

#[test]
fn appended_targets_respect_the_last_number_and_conversion_words() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, key, word) in [
        ("5 pm - 9 am", "hour", "h"),
        ("tomorrow at midnight - now", "hour", "h"),
        ("5M", "inch", "in"),
        ("5b km", "inch", "inches"),
        ("3 m^2", "inch^2", "inches²"),
        ("1 h + 30 m", "second", "s"),
        ("1h30m", "second", "s"),
        ("15% of 8000 kg/m3", "gram/liter", "g/L"),
        ("$(2+3)", "EUR", "EUR"),
        ("$-5", "EUR", "EUR"),
        ("80 € 20% off", "USD", "USD"),
        ("5 m * asin(0.5)", "foot", "ft"),
    ] {
        let buttons = e.answer(text, &r).buttons;
        assert!(
            buttons.iter().any(|b| b.key == key && b.text == word),
            "{text} → {buttons:?}"
        );
    }
    assert_eq!(
        e.answer("5 ft 3 in in cm", &r).parsed.unwrap().text,
        "5 feet + 3 inches → centimeters"
    );
}

#[test]
fn a_target_after_a_call_can_convert_the_whole_sum() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (input, unit) in [
        ("13 TeV - 2 * 6.5 TeV / log3(10)", "joule"),
        ("100 usd + 50 eur / ln e^3", "JPY"),
        ("$80 + 20% of $50 * sinh(1)", "EUR"),
    ] {
        let before = e.answer(input, &r);
        let buttons = before.buttons;
        let word = buttons.iter().find(|entry| entry.key == unit);
        assert!(word.is_some(), "{input} → {buttons:?}");
        let edited = e.answer(&format!("{input} {}", word.unwrap().text), &r);
        assert_eq!(edited.answers[0].key.as_deref(), Some(unit));
        assert!(
            edited
                .parsed
                .unwrap()
                .text
                .starts_with(&format!("{} → ", before.parsed.unwrap().text))
        );
    }
    // A unit that completes a valid term still belongs to that term.
    let sum = e.answer("3 m + sqrt(9) ft", &r);
    assert_eq!(sum.parsed.unwrap().text, "3 meters + sqrt(9) feet");
}

#[test]
fn additional_targets_preserve_the_expression_and_displayed_amount() {
    for (languages, format, text, required) in [
        (&["en"][..], "en", "5:30 - 4:15", "hour"),
        (&["en"][..], "en", "23:59:59 - 0:00:01", "minute"),
        (&["en"][..], "en", "25:10 - 9:00", "day"),
        (&["ar"][..], "ar", "100 ريال في الساعة", "SAR/millisecond"),
        (&["eu"][..], "eu", "80 € gehi %21", "USD"),
        (&["eu"][..], "eu", "80 euro ken %20", "USD"),
        (&["gl", "en"][..], "en", "5a", "milliampere"),
        (
            &["en"][..],
            "en",
            "10 kΩ * 100 µF * ₹10",
            "INR*kiloohm*microfarad",
        ),
        (
            &["en"][..],
            "en",
            "10 kg for 5 days * log 1000",
            "kilogram/day",
        ),
        // In these bilingual rows the letter after the amount can also be an article.
        (&["en", "af"][..], "en", "12v * 2a", "watt"),
        (&["af", "en"][..], "en", "5a", "milliampere"),
        (&["es"][..], "es", "5 kilos y medio", "pound"),
    ] {
        let e = engine(languages, "en");
        let r = request(format);
        let before = e.answer(text, &r);
        let line = before.parsed.unwrap().text;
        let row = before.buttons;
        assert!(row.iter().any(|b| b.key == required), "{text}: {row:?}");
        for button in row {
            let query = format!("{text} {}", button.text);
            let edited = e.answer(&query, &r);
            let new_line = edited.parsed.unwrap().text;
            assert!(
                new_line.starts_with(&format!("{line} → ")),
                "{query}: {new_line}"
            );
            let main = &edited.answers[0];
            assert_eq!(main.key.as_ref(), Some(&button.key), "{query}");
            if let Some(shown) = before.answers.iter().find(|a| a.key == main.key) {
                assert_eq!(main.number, shown.number, "{query}");
            }
        }
    }
}

#[test]
fn inverse_targets_after_a_leading_symbol_keep_the_original_currency() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for text in ["1 / USD 10", "1 / $10", "cosh(i*pi) / 15% off $89"] {
        let result = e.answer(text, &r);
        let buttons = result.buttons;
        assert_eq!(buttons[0].key, "/USD", "{text}");
        for suffix in ["USD⁻¹", "USD^-1"] {
            let edit = format!("{text} {suffix}");
            let after = e.answer(&edit, &r);
            assert_eq!(after.answers[0].key.as_deref(), Some("/USD"), "{edit}");
            assert_eq!(
                after.parsed.unwrap().text,
                format!("{} → USD^-1", result.parsed.as_ref().unwrap().text),
                "{edit}"
            );
        }
    }
}

#[test]
fn a_scale_before_a_unit_stays_a_scale_when_a_target_is_added() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let answer = e.answer("5k miles", &r);
    let buttons = answer.buttons;
    let target = buttons.iter().find(|b| b.key == "inch").unwrap();
    assert_eq!(target.text, "in");
    let converted = e.answer(&format!("5k miles {}", target.text), &r);
    assert_eq!(converted.parsed.unwrap().text, "5000 miles → inches");
    assert_eq!(converted.answers[0].number, "316,800,000");
    let explicit = e.answer("5k in miles", &r);
    assert_eq!(explicit.parsed.unwrap().text, "5 kilometers → miles");
}

#[test]
fn a_bare_denominator_can_be_followed_by_a_compound_target() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (text, key) in [
        ("$20/h for KM", "EUR/hour/kilometer"),
        ("$20/h for TeV", "USD/hour/joule"),
    ] {
        let original = e.answer(text, &r);
        let buttons = original.buttons;
        let word = buttons.iter().find(|button| button.key == key).unwrap();
        let converted = e.answer(&format!("{text} {}", word.text), &r);
        assert_eq!(converted.answers[0].key.as_deref(), Some(key));
        assert!(
            converted
                .parsed
                .unwrap()
                .text
                .starts_with(&format!("{} → ", original.parsed.unwrap().text))
        );
    }
}

#[test]
fn a_target_after_a_divisor_converts_the_entire_quotient() {
    for (code, amount, target, key) in [
        ("ko", "(1시간 30분은 몇 분) / 2", "몇 초", "second"),
        (
            "ky",
            "(жарым саат канча секунд) / 2",
            "канча мүнөт",
            "minute",
        ),
    ] {
        let e = engine(&[code], code);
        let r = request("en");
        let original = e.answer(amount, &r);
        let buttons = original.buttons;
        assert!(
            buttons.iter().any(|b| b.key == key && b.text == target),
            "{amount} → {buttons:?}"
        );
        let edited = e.answer(&format!("{amount} {target}"), &r);
        assert_eq!(edited.answers[0].key.as_deref(), Some(key), "{amount}");
        assert!(
            edited
                .parsed
                .unwrap()
                .text
                .starts_with(&format!("{} → ", original.parsed.unwrap().text))
        );
    }
}

#[test]
fn a_clock_with_a_conversion_particle_keeps_the_whole_requested_unit() {
    let e = engine(&["ko"], "ko");
    let r = request("en");
    for (text, target) in [("1:30은 몇 분", "몇 분"), ("1시간 30분은 몇 분", "분")] {
        let parsed = e.answer(text, &r).parsed.unwrap();
        assert_eq!(
            parsed.segments.last().unwrap().source.text(text),
            Some(target)
        );
    }
}

#[test]
fn a_number_suffix_may_already_be_a_duration_in_another_active_language() {
    let r = request("en");
    for (language, text, original, target) in [
        ("da", "2t", "2 hours", "week"),
        ("de", "5 T", "5 days", "week"),
        ("fil", "1h30m", "1 hour + 30 minutes", "second"),
    ] {
        let e = engine(&[language, "en"], "en");
        let amount = e.answer(text, &r);
        assert_eq!(amount.parsed.unwrap().text, original);
        let buttons = amount.buttons;
        let option = buttons.iter().find(|b| b.key == target);
        assert!(option.is_some(), "{language} {text} → {buttons:?}");
        let converted = e.answer(&format!("{text} {}", option.unwrap().text), &r);
        assert_eq!(converted.answers[0].key.as_deref(), Some(target));
        assert!(
            converted
                .parsed
                .unwrap()
                .text
                .starts_with(&format!("{original} → "))
        );
    }
}

#[test]
fn an_implicit_part_can_have_a_target_that_doubles_as_a_conversion_word() {
    // The Romanian verb can also be read as a unit symbol.
    for codes in [["ro", "en"], ["en", "ro"]] {
        let e = engine(&codes, "en");
        let r = request("en");
        for amount in ["5 ft 11", "1 m 80"] {
            let original = e.answer(amount, &r);
            let buttons = original.buttons;
            assert!(
                buttons
                    .iter()
                    .any(|b| b.key == "astronomical-unit" && b.text == "AU"),
                "{amount} {buttons:?}"
            );
            let target = e.answer(&format!("{amount} AU"), &r);
            assert_eq!(target.answers[0].key.as_deref(), Some("astronomical-unit"));
            assert!(
                target
                    .parsed
                    .unwrap()
                    .text
                    .starts_with(&format!("{} → ", original.parsed.unwrap().text))
            );
        }
        assert_eq!(
            e.answer("5 ft 11 in", &r).parsed.unwrap().text,
            "5 feet + 11 inches"
        );
    }
}

#[test]
fn buttons_complete_a_conversion_in_every_language() {
    let mut failures = Vec::new();
    for code in language_codes() {
        let words = unitcast_catalog::language_files(code).unwrap().words;
        let marker = words
            .lines()
            .find_map(|line| line.strip_prefix("in: "))
            .unwrap()
            .split(", ")
            .find(|word| !word.contains('_') && !word.ends_with('-'))
            .unwrap();
        let e = engine(&[code], code);
        let r = request(code);
        let pending = format!("20° {marker}");
        let row = e.answer(&pending, &r).buttons;
        if row.is_empty() {
            failures.push(format!("{code} {pending} has no buttons"));
        }
        for button in row {
            let full = format!("{pending} {}", button.text);
            let after = e.answer(&full, &r);
            if after.answers.first().and_then(|a| a.key.as_ref()) != Some(&button.key)
                || !after.units.iter().any(|id| id == "degree")
            {
                failures.push(format!(
                    "{code} {full} -> {:?} {:?}",
                    after.parsed.map(|p| p.text),
                    after.error
                ));
            }
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn rotational_frequency_buttons_keep_the_turn_convention() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let row = keys(&e, "1 rpm", &r);
    assert!(row.iter().any(|key| key == "hertz"));
    assert!(!row.iter().any(|key| key == "minute" || key == "hour"));
}

#[test]
fn recent_angles_do_not_supply_buttons_for_an_ordinary_ratio() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    let text = "30° in rad";
    r.favourites = e.answer(text, &r).record(text, &r, None).unwrap().scores;
    let row = keys(&e, "40 h/week", &r);
    assert!(
        !row.iter().any(|id| id == "degree" || id == "radian"),
        "{row:?}"
    );
}

#[test]
fn recent_angles_preserve_the_meaning_of_a_copied_duration() {
    let e = engine(&["it"], "it");
    let mut r = request("it");
    for text in ["30° in rad", "45° in rad"] {
        let record = e.answer(text, &r).record(text, &r, None).unwrap();
        r.favourites = record.scores;
        r.languages = record.language_scores;
    }
    let text = "1470 min";
    let result = e.answer(text, &r);
    let index = result
        .answers
        .iter()
        .position(|a| a.kind == Kind::Combined)
        .unwrap();
    let copy = &result.answers[index]
        .copies
        .iter()
        .find(|c| c.way == Way::WithUnits)
        .unwrap()
        .text;
    let record = result.record(text, &r, Some(index)).unwrap();
    r.favourites = record.scores;
    r.languages = record.language_scores;
    let pasted = e.answer(copy, &r);
    assert!(
        pasted.units.iter().any(|unit| unit == "day"),
        "{copy}: {:?}",
        pasted.units
    );
    let converted = e.answer(&format!("{copy} in secondi"), &r);
    assert_eq!(converted.answers[0].key.as_deref(), Some("second"));
    assert_eq!(converted.answers[0].number, "88.200");
}
