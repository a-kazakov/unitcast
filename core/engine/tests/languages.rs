#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]
mod support;
use support::{engine, request};
use unitcast::{Engine, Pick, Response, Scores};

fn answer(
    e: &Engine,
    text: &str,
    units: &[(&str, i32)],
    written: &[(&str, i32)],
    picks: Vec<Pick>,
) -> Response {
    let mut r = request("en");
    r.count = 1;
    let scores = |items: &[(&str, i32)]| {
        Scores::decode(
            &items
                .iter()
                .map(|(key, n)| format!("{n}\t{}\t{key}", r.now.as_millisecond()))
                .collect::<Vec<_>>()
                .join("\n"),
        )
    };
    r.favourites = scores(units);
    r.languages = scores(written);
    r.picks = picks;
    e.answer(text, &r)
}
fn describe(r: &Response) -> String {
    let mut result = r
        .parsed
        .as_ref()
        .map(|p| p.text.clone())
        .unwrap_or_else(|| format!("{:?}", r.error));
    for m in &r.menus {
        result.push_str(" | ");
        result.push_str(
            &m.options
                .iter()
                .map(|o| {
                    if o.reading == m.selected {
                        format!("[{}]", o.name)
                    } else {
                        o.name.clone()
                    }
                })
                .collect::<Vec<_>>()
                .join(" / "),
        );
    }
    result
}
#[test]
fn language_order_and_evidence() {
    check_readings(include_str!("fixtures/language_order.txt").lines());
}

#[test]
fn ambiguous_short_forms_offer_the_other_readings() {
    check_readings(
        include_str!("../../data/corpus/short_forms.txt")
            .lines()
            .filter(|line| !line.starts_with('#') && line.matches(" | ").count() >= 3),
    );
}

fn check_readings<'a>(rows: impl Iterator<Item = &'a str>) {
    let mut failures = vec![];
    for row in rows {
        let mut parts = row.splitn(3, " | ");
        let pair = parts.next().unwrap();
        let query = parts.next().unwrap();
        let expected = parts.next().unwrap();
        let e = engine(&pair.split(", ").collect::<Vec<_>>(), "en");
        let actual = describe(&answer(&e, query, &[], &[], vec![]));
        if actual != expected {
            failures.push(format!("{row} => {actual}"))
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}
#[test]
fn same_role_in_two_languages_does_not_add_a_menu_or_a_score() {
    for other in ["af", "am"] {
        let e = engine(&["en", other], "en");
        let r = answer(&e, "7 in in cm", &[], &[], vec![]);
        assert_eq!(describe(&r), "7 inches → centimeters");
        assert!(r.readings.is_empty());
        assert_eq!(r.units, ["inch", "centimeter"]);
    }
}
#[test]
fn habits_break_ties_but_do_not_override_dimensions() {
    let cents = &[("EUR-cent", 4)];
    for pair in [["de", "es"], ["es", "de"]] {
        let e = engine(&pair, "en");
        let line = |q, u, w| answer(&e, q, u, w, vec![]).parsed.unwrap().text;
        assert_eq!(line("5 ct", cents, &[]), "5 euro cents");
        assert_eq!(
            line("5 ct", &[("carat", 12), ("EUR-cent", 4)], &[]),
            "5 carats"
        );
        assert_eq!(line("5 ct", &[], &[("de", 2)]), "5 euro cents");
        assert_eq!(line("5 ct", &[], &[("es", 3), ("de", 1)]), "5 carats");
        assert_eq!(
            line("5 ct", &[("EUR-cent", 9)], &[("es", 1)]),
            "5 euro cents"
        );
        assert_eq!(line("5 ct", cents, &[("es", 9)]), "5 carats");
        assert_eq!(
            line("5 ct + 30 g", cents, &[("de", 9)]),
            "5 carats + 30 grams"
        );
        let original = line("5 ct", &[], &[]);
        assert_eq!(
            line("5 ct", &[("EUR-cent", 1), ("carat", 1)], &[]),
            original
        );
    }
    let e = engine(&["pl", "en"], "en");
    assert_eq!(
        answer(&e, "1w2d", &[], &[("en", 2)], vec![])
            .parsed
            .unwrap()
            .text,
        "1 week + 2 days"
    );
    for pair in [["en", "es"], ["es", "en"]] {
        let e = engine(&pair, "en");
        let line = |w| answer(&e, "5 mil USD", &[], w, vec![]).parsed.unwrap().text;
        assert_eq!(line(&[("es", 2)]), "5000 USD");
        assert_eq!(line(&[("es", 1), ("en", 1)]), line(&[]));
    }
}

fn pick(r: &Response, index: usize) -> Vec<Pick> {
    let m = &r.menus[0];
    vec![Pick {
        start: m.span.start,
        end: m.span.end,
        reading: m.options[index].reading.clone(),
        default: false,
    }]
}
#[test]
fn chosen_reading_teaches_the_language_and_the_meaning() {
    let e = engine(&["en", "es"], "en");
    let r = answer(&e, "5 mil USD", &[], &[], vec![]);
    let picked = answer(&e, "5 mil USD", &[], &[], pick(&r, 1));
    assert_eq!(describe(&picked), "5000 USD | 5,000,000 / [5000]");
    assert_eq!(picked.languages, ["es"]);
    for (weight, written) in [(4, vec![]), (1, vec![("es", 1)])] {
        let used = picked
            .units
            .iter()
            .map(|k| (k.as_str(), weight))
            .collect::<Vec<_>>();
        assert_eq!(
            answer(&e, "7 mil EUR", &used, &written, vec![])
                .parsed
                .unwrap()
                .text,
            "7000 EUR"
        );
    }
    let e = engine(&["es", "de"], "en");
    let r = answer(&e, "5 ct", &[], &[], vec![]);
    assert!(r.languages.is_empty());
    let chosen = answer(&e, "5 ct", &[], &[], pick(&r, 1));
    assert_eq!(chosen.units, ["EUR-cent"]);
    assert_eq!(chosen.languages, ["de"]);
    let e = engine(&["de", "es"], "en");
    assert_eq!(
        answer(&e, "5 ct + 3 gramos", &[], &[], vec![]).languages,
        ["es"]
    );
}
#[test]
fn scale_preferences_choose_between_competing_multipliers() {
    let e = engine(&["en", "id"], "en");
    let r = answer(&e, "5m IDR", &[], &[], vec![]);
    let picked = answer(&e, "5m IDR", &[], &[], pick(&r, 1));
    assert_eq!(picked.parsed.unwrap().text, "5,000,000,000 IDR");
    let mut used = picked
        .units
        .iter()
        .map(|k| (k.as_str(), 4))
        .collect::<Vec<_>>();
    used.push(("meter", 2));
    for (query, expected) in [("7m IDR", "7,000,000,000 IDR"), ("7m", "7 meters")] {
        assert_eq!(
            answer(&e, query, &used, &[], vec![]).parsed.unwrap().text,
            expected
        );
    }
}
#[test]
fn ambiguous_target_can_be_typed_again() {
    let e = engine(&["en", "fr"], "en");
    for (query, line) in [
        ("1 L in cc", "1 liter → cc"),
        ("9 g/L in g/cc", "9 grams/liter → grams/cc"),
    ] {
        let r = answer(&e, query, &[], &[], vec![]);
        assert_eq!(r.parsed.unwrap().text, line);
        let labels = |response: Response| {
            response
                .answers
                .into_iter()
                .map(|a| a.label)
                .collect::<Vec<_>>()
        };
        assert_eq!(
            labels(answer(&e, query, &[], &[], vec![])),
            labels(answer(&e, line, &[], &[], vec![]))
        );
    }
}

#[test]
fn repeated_connectors_can_play_different_roles_in_one_question() {
    let e = engine(&["sw"], "en");
    for (query, expected) in [
        (
            "km 100 kwa saa kwa maili kwa saa",
            "100 kilometers/hour → miles/hour",
        ),
        ("dola 100 ni shilingi ngapi za Kenya", "100 USD → KES"),
    ] {
        let r = e.answer(query, &request("sw"));
        assert_eq!(r.error, None, "{query}");
        assert_eq!(r.parsed.unwrap().text, expected, "{query}");
    }
}

#[test]
fn a_compound_target_keeps_factors_outside_the_ambiguous_abbreviation() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let a = e.answer("1 PB in Gbps*days", &r);
    let parsed = a.parsed.unwrap();
    assert!(parsed.text.contains("days"), "{}", parsed.text);
    let again = e.answer(&parsed.text, &r);
    assert_eq!(again.answers, a.answers);
    assert!(
        parsed
            .segments
            .iter()
            .any(|s| s.source.start == 13 && s.source.end == 17)
    );
}

#[test]
fn case_in_a_prefixed_target_does_not_introduce_a_second_answer() {
    let e = engine(&["en"], "en");
    for (q, text) in [
        ("3/4 in in mm", "19.05 mm"),
        ("30 MPa in N/mm²", "30 N/mm²"),
    ] {
        let a = e.answer(q, &request("en"));
        assert_eq!(a.answers.len(), 1, "{q}");
        assert_eq!(a.answers[0].text, text);
    }
}

#[test]
fn menus_keep_only_meanings_used_by_the_calculation() {
    for (active, text) in [
        (vec!["en"], "12 meters² * 3"),
        (vec!["es"], "3 m en cm"),
        (vec!["en"], "250 g * 18 chf/kg"),
        (vec!["ko"], "섭씨 180도를 화씨로"),
        (vec!["ko"], "화씨 100도는 섭씨 몇 도"),
        (vec!["ja"], "摂氏180度を華氏に"),
        (vec!["es", "en"], "1200 mxn / 3 en usd"),
    ] {
        let e = engine(&active, "en");
        let a = e.answer(text, &request(active[0]));
        assert!(a.error.is_none(), "{text}: {:?}", a.error);
        assert!(a.menus.is_empty(), "{text}: {:?}", a.menus);
        assert!(!a.many_targets, "{text}");
    }
}

#[test]
fn a_price_per_unit_uses_the_money_reading_before_a_mechanical_one() {
    let e = engine(&["en"], "en");
    let a = e.answer("300 g at 12 pounds per kilo", &request("en"));
    assert_eq!(a.answers[0].text, "3.60 GBP");
}

#[test]
fn capitalization_and_a_scalar_product_leave_real_choices() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (query, other) in [("60 W * 3", "weeks"), ("3 * 5 oz", "US fluid ounces")] {
        let result = e.answer(query, &r);
        assert!(
            result
                .menus
                .iter()
                .flat_map(|m| &m.options)
                .any(|o| o.name == other),
            "{query}"
        );
    }
}

#[test]
fn a_trigonometric_argument_cannot_have_an_affine_scale() {
    let e = engine(&["en"], "en");
    let a = e.answer("3 sin 30 deg", &request("en"));
    assert_eq!(a.answers[0].text, "1.5");
    assert!(a.menus.is_empty());
}

#[test]
fn shared_symbols_do_not_teach_a_language() {
    for other in ["de", "es", "ar", "ko", "ja"] {
        let r = request(other);
        let e = engine(&["en", other], "en");
        for q in ["60 mph / 3 s", "1 Mbps", "5 psi", "10 km → mi"] {
            let a = e.answer(q, &r);
            assert!(a.error.is_none(), "{q} {other}");
            assert!(
                !a.languages.iter().any(|c| c == "en"),
                "{q} {other}: {:?}",
                a.languages
            );
        }
    }
}

#[test]
fn a_target_with_two_ordinary_prefixes_keeps_both_readings() {
    let e = engine(&["en"], "en");
    let a = e.answer("2 s in ms", &request("en"));
    assert!(a.many_targets);
    assert_eq!(
        a.answers
            .iter()
            .map(|a| a.unit.as_str())
            .collect::<Vec<_>>(),
        ["ms", "Ms"]
    );
}

#[test]
fn a_second_language_keeps_the_first_languages_reading_when_both_fit() {
    let mut r = request("en");
    r.count = 1;
    let first = engine(&["en"], "en");
    let mut failed = Vec::new();
    for (other, text) in [
        ("id", "60 m h"),
        ("de", "8oz/2 in g"),
        ("ro", "pi/2 in deg"),
        ("id", "100M INR"),
        ("sk", "5 mil km"),
        ("az", "-i"),
        ("az", "0 km/h in min/km"),
        ("az", "5 mil km"),
        ("et", "300k K"),
        ("fil", "10 miles at 3 m/km"),
        ("fr", "pi/2 in deg"),
        ("id", "1.5m m2"),
        ("it", "22 in + 14 in + 9 in in cm"),
        ("lv", "1 hour and 20 minutes"),
        ("lv", "100000 s in hours, minutes, and seconds"),
        ("pl", "1 w + 2 days in hours"),
        ("pl", "1 w hours"),
    ] {
        let alone = first.answer(text, &r);
        assert_eq!(alone.error, None, "{text}");
        let expected = &alone.answers[0].text;
        let result = engine(&["en", other], "en").answer(text, &r);
        if result.answers.first().map(|a| &a.text) != Some(expected) {
            failed.push(format!(
                "{other} {text}: {:?} {:?}",
                result.error,
                result.parsed.map(|p| p.text)
            ));
        }
    }
    assert!(failed.is_empty(), "{failed:#?}");
}

#[test]
fn a_written_denomination_or_rate_restricts_source_menus() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (query, value, removed) in [
        ("1 mm in miles", "0.000000621 mi", "megameter"),
        ("60 W * 5 h * $0.3/kWh", "0.09 USD", "week"),
        ("400 m at 4 kg/km", "1.6 kg", "minute"),
        ("3 pounds at 2 kg/lb", "6 kg", "GBP"),
        ("5 pounds 50 pence", "7.03 USD", "EGP"),
    ] {
        let a = e.answer(query, &r);
        assert_eq!(a.answers[0].text, value, "{query}");
        assert!(
            a.menus
                .iter()
                .flat_map(|m| &m.options)
                .all(|o| !o.reading.contains(removed)),
            "{query}: {:?}",
            a.menus
        );
    }
}

#[test]
fn either_side_of_a_rate_can_cancel_a_source_unit() {
    let e = engine(&["en"], "en");
    for (text, first, pick, parsed, alternative) in [
        (
            "400 m at 4 min/km",
            "1.6 min",
            "4:5:1*minute^1",
            "400 minutes ÷ 4 minutes/kilometer",
            "100 km",
        ),
        (
            "3 pounds at 2 usd/lb",
            "6.00 USD",
            "2:8:1*GBP^1",
            "3 GBP ÷ 2 USD/pound",
            "1.92 lb",
        ),
    ] {
        let mut r = request("en");
        let a = e.answer(text, &r);
        assert_eq!(a.answers[0].text, first, "{text}");
        let choice = Pick::decode(pick).unwrap();
        assert!(
            a.menus
                .iter()
                .flat_map(|m| &m.options)
                .any(|o| o.reading == choice.reading),
            "{text}"
        );
        r.picks.push(choice);
        let selected = e.answer(text, &r);
        assert_eq!(selected.parsed.unwrap().text, parsed, "{text}");
        assert_eq!(selected.answers[0].text, alternative, "{text}");
    }
}

#[test]
fn language_choices_distinguish_words_from_shared_formulas() {
    let e = engine(&["en", "am"], "en");
    let r = request("en");
    for text in ["50 lb - 2 * 3.5 kg in lb", "sh(1)"] {
        assert!(e.answer(text, &r).menus.is_empty(), "{text}");
    }
    for text in ["one hundred and five * 2", "10 km / 4 in miles"] {
        assert_eq!(e.answer(text, &r).menus.len(), 1, "{text}");
    }
    assert_eq!(e.answer("th(0.5)", &r).languages, ["en"]);
    let other = engine(&["am", "en"], "en");
    assert_eq!(
        other.answer("3 kg * 4 in lb", &r).answers[0].text,
        "12 kg·in·lbf"
    );
}

#[test]
fn a_bilingual_menu_has_distinct_readings_in_either_order() {
    let r = request("en");
    for codes in [["en", "am"], ["am", "en"]] {
        let e = engine(&codes, "en");
        for q in ["5 in in in", "-12 cm in inches", "2 ft in in"] {
            let a = e.answer(q, &r);
            assert!(
                a.error.is_none() && a.menus.is_empty() && a.readings.is_empty(),
                "{codes:?} {q} {:?} {:?}",
                a.menus,
                a.readings
            );
        }
        let a = e.answer("8oz/2 in g", &r);
        assert_eq!(a.menus.len(), 1);
        assert_eq!(a.menus[0].options.len(), 2);
        assert_eq!(a.menus[0].options[0].name, a.parsed.unwrap().text);
        let a = e.answer("2 PB / 330000000 in MB", &r);
        let line = a.parsed.unwrap();
        let m = a.menus.iter().find(|m| m.span.start == 17).unwrap();
        assert!(m.options.iter().any(|o| o.name.ends_with("→ MB/inch")));
        let infinite = e.answer("5 liters / 0 in gallons", &r);
        assert!(
            infinite.menus[0]
                .options
                .iter()
                .any(|o| o.name.ends_with("→ gallons/inch"))
        );
        assert_eq!(
            m.options
                .iter()
                .find(|o| o.reading == m.selected)
                .unwrap()
                .name,
            line.text
        );
    }
}

#[test]
fn history_keeps_the_denomination_but_ignores_unrelated_leading_targets() {
    let r = request("en");
    let e = engine(&["en"], "en");
    assert!(e.answer("seconds in 3 days", &r).readings.is_empty());
    let divided = e.answer("5.5 EUR to EUR cents", &r);
    assert_eq!(divided.answers.len(), 1);
    assert_eq!(divided.readings.len(), 1);
    assert_eq!(divided.readings[0].reading, "1*EUR-cent^1");
    assert_eq!(divided.readings[0].start, 15);
    for q in [
        "5.5 usd in usd+cents",
        "5.5 eur in eur+cents",
        "5.5 usd/h in usd+cents",
    ] {
        assert!(e.answer(q, &r).readings.is_empty(), "{q}");
    }
    for codes in [["en", "am"], ["am", "en"]] {
        let e = engine(&codes, "en");
        for q in ["5 ft 3 in in cm", "30 psi * 6 in2 in lbf"] {
            let a = e.answer(q, &r);
            assert_eq!(
                a.answers[0].text,
                if q.starts_with("5 ft") {
                    "160.02 cm"
                } else {
                    "180 lbf"
                }
            );
            assert_eq!(a.menus.len(), 1, "{q} {codes:?} {:?}", a.menus);
            assert_eq!(a.menus[0].span.start, q.rfind("in").unwrap());
        }
        assert!(e.answer("in a week", &r).menus.is_empty());
    }
    let e = engine(&["en", "af"], "en");
    assert!(
        e.answer("5k in miles", &r).menus[0]
            .options
            .iter()
            .any(|o| o.name == "5000")
    );
}

#[test]
fn a_grouped_conversion_keeps_its_target_before_arithmetic() {
    let e = engine(&["da"], "da");
    let r = request("da");
    for (q, expected) in [
        ("5 miles i km", "5 miles → kilometer"),
        ("(5 miles i km) / 2", "(5 miles → kilometer) ÷ 2"),
        ("(5 miles → km) / 2", "(5 miles → kilometer) ÷ 2"),
    ] {
        assert_eq!(e.answer(q, &r).parsed.unwrap().text, expected, "{q}");
    }
}

#[test]
fn a_power_ends_the_quantity_before_a_competing_unit_list() {
    let e = engine(&["am", "en"], "en");
    let r = request("en");
    let rate = e.answer("55 gal / 1000 ft^2 in mm", &r);
    assert_eq!(rate.answers.len(), 2);
    assert!(rate.answers.iter().all(|a| a.text == "2.24 mm"));
    for (q, expected) in [
        ("sqrt 16 m^2 in ft", "sqrt(16 meters^2) → in + feet"),
        (
            "55 gal / 1000 ft^2 in mm",
            "55 US gallons ÷ 1000 feet^2 → in + millimeters",
        ),
        ("pi/2 in deg", "(pi ÷ 2) radians → degrees"),
    ] {
        assert_eq!(e.answer(q, &r).parsed.unwrap().text, expected, "{q}");
    }
}

#[test]
fn a_written_rate_links_each_part_to_its_own_word() {
    let r = request("en");
    let e = engine(&["af"], "en");
    let line = e.answer("100 km per uur in m/s", &r).parsed.unwrap();
    assert_eq!(line.segments[1].source, unitcast::Span { start: 4, end: 6 });
    assert_eq!(
        line.segments[2].source,
        unitcast::Span { start: 11, end: 14 }
    );

    let e = engine(&["en", "as"], "en");
    let line = e.answer("30 psi * 6 in2 in lbf", &r).parsed.unwrap();
    assert!(
        line.segments
            .iter()
            .any(|s| s.source == unitcast::Span { start: 11, end: 14 })
    );
}

#[test]
fn case_restricted_symbols_do_not_add_choices_for_lowercase_distances() {
    let r = request("en");
    for (code, symbol, meaning) in [
        ("bs", "KM", "5 BAM"),
        ("hr", "KM", "5 BAM"),
        ("sr", "KM", "5 BAM"),
        ("pl", "KM", "5 metric horsepower"),
        ("sl", "KM", "5 metric horsepower"),
        ("es", "M", "5 nautical miles"),
    ] {
        let e = engine(&[code], "en");
        let upper = e.answer(&format!("5 {symbol}"), &r);
        assert_eq!(upper.parsed.unwrap().text, meaning, "{code}");
        let lower = e.answer(&format!("5 {}", symbol.to_lowercase()), &r);
        assert!(
            lower
                .menus
                .iter()
                .flat_map(|m| &m.options)
                .all(|o| !meaning.ends_with(&o.name)),
            "{code}"
        );
        if symbol == "KM" {
            assert!(lower.readings.is_empty(), "{code}");
        }
    }
}

#[test]
fn shared_symbols_offer_both_the_connector_and_the_measurement() {
    let r = request("en");
    for code in ["be", "kk", "ky", "mn", "ru", "uk"] {
        let e = engine(&["en", code], "en");
        let a = e.answer("10 km / 4 in miles", &r);
        assert_eq!(a.answers[0].text, "1.55 mi", "{code}");
        assert_eq!(a.menus.len(), 1, "{code}");
        assert_eq!(a.menus[0].options.len(), 2, "{code}");
        assert_eq!(
            a.menus[0].options[1].name,
            "10 kilometers ÷ 4 inches → miles/inch"
        );
    }
}

#[test]
fn a_complete_amount_is_incompatible_with_a_scalar_summand() {
    let e = engine(&["am"], "am");
    let r = request("am");
    let price = "80 ብር በ20% ቅናሽ";
    assert!(!e.answer(price, &r).answers.is_empty());
    for text in [format!("46248 + {price}"), format!("46248 + ({price})")] {
        assert_eq!(
            e.answer(&text, &r).error.unwrap().reason,
            unitcast::Reason::IncompatibleUnits
        );
    }
}

#[test]
fn a_discount_uses_its_word_for_the_implied_whole() {
    let r = request("en");
    for (lang, text, segment, expected) in [
        ("zh", "80打8折", 1, "8"),
        ("sl", "80 z 20% popusta", 1, "popusta"),
        ("be", "80 са зніжкай 20%", 1, "зніжкай"),
    ] {
        let e = engine(&[lang], "en");
        let line = e.answer(text, &r).parsed.unwrap();
        assert_eq!(
            line.segments[segment].source.text(text),
            Some(expected),
            "{text}"
        );
    }
}

#[test]
fn grouped_questions_keep_their_answer_in_arithmetic() {
    for (code, phrase, expected) in [
        ("ja", "1時間30分は何分", "90 min"),
        ("az", "1:30 dəqiqəyə", "90 min"),
    ] {
        let e = engine(&[code], "en");
        let r = request("en");
        let inner = e.answer(phrase, &r);
        assert_eq!(inner.answers[0].text, expected);
        let scaled = e.answer(&format!("({phrase}) / 50625"), &r);
        assert_eq!(scaled.answers[0].text, "106.67 ms");
    }
}

#[test]
fn a_shared_suffix_selects_the_contextual_reading_and_keeps_the_other_unit() {
    for codes in [["ar", "en"], ["en", "ar"]] {
        let e = engine(&codes, "en");
        for q in ["$30/h for 30m in USD", "30m at 7 knots in km"] {
            let a = e.answer(q, &request("en"));
            let m = a
                .menus
                .iter()
                .find(|m| m.span.start == q.find('m').unwrap())
                .unwrap();
            let scaled = q.starts_with('$');
            assert_eq!(m.options.len(), if scaled { 3 } else { 2 });
            assert_eq!(m.options.iter().any(|o| o.name == "30,000,000"), scaled);
            assert!(
                m.options
                    .iter()
                    .any(|o| o.reading == m.selected && o.name == "minutes")
            );
            assert!(m.options.iter().any(|o| o.name == "meters"));
        }
    }
}

#[test]
fn a_conversion_marker_can_exchange_places_with_a_powered_unit() {
    let e = engine(&["es", "en"], "en");
    let a = e.answer("30 psi * 6 in2 in lbf", &request("en"));
    assert_eq!(a.menus.len(), 2);
    assert_eq!(a.menus[0].span.start, 11);
    assert_eq!(a.menus[1].span.start, 15);
    assert_eq!(a.menus[0].options[1].name, a.menus[1].options[0].name);
}

#[test]
fn a_bare_part_cannot_form_a_product_without_an_amount() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for text in ["s·A", "min * kg"] {
        let failure = e.answer(text, &r).error.unwrap();
        assert_eq!(failure.reason, unitcast::Reason::IncompatibleUnits);
        assert_eq!(failure.span.text(text), Some(text));
    }
    assert_eq!(e.answer("1 s·A", &r).answers[0].text, "1 C");
}

#[test]
fn shared_symbols_preserve_incompatible_conversions() {
    for code in ["ar", "es", "de", "ja", "ko"] {
        let e = engine(&[code, "en"], "en");
        let r = request("en");
        for text in ["0xFF in kg", "9.8 m/s^2 in m/s"] {
            let failure = e.answer(text, &r).error.unwrap();
            assert_eq!(failure.reason, unitcast::Reason::IncompatibleUnits);
            assert_eq!(failure.span.text(text), Some(text));
        }
    }
}

#[test]
fn borrowed_symbols_do_not_displace_a_local_spelling() {
    let r = request("en");
    for code in ["be", "kk", "ky", "mn", "ru", "uk"] {
        let e = engine(&[code, "en"], "en");
        for (text, expected) in [
            (
                "19.3 g/cm^3 * 2 cm^3",
                "19.3 grams/centimeter^3 × 2 centimeters^3",
            ),
            (
                "(3 g + 4 g) / (2 ml + 3 ml) in g/ml",
                "(3 grams + 4 grams) ÷ (2 milliliters + 3 milliliters) → grams/ml",
            ),
            ("5 g/ml in g/100ml", "5 grams/milliliter → grams/100 ml"),
            ("3000mah", "3000 milliampere-hours"),
            ("5 mw", "5 milliwatts"),
            ("95 kb", "95 kilobytes"),
            ("95 Kb", "95 kilobits"),
            ("3 kg * 4 in lb", "3 kilograms × 4 → pounds"),
            ("8oz/2 in g", "8 ounces ÷ 2 → grams"),
        ] {
            let a = e.answer(text, &r);
            assert_eq!(a.parsed.unwrap().text, expected, "{code} {text}");
        }
    }
}

#[test]
fn written_signs_and_target_positions_resolve_competing_prepositions() {
    let r = request("en");
    let a = engine(&["en", "sl"], "en").answer("5 km in mi+km", &r);
    assert_eq!(a.answers[0].text, "3 mi 0.171968 km");
    for (code, text, expected) in [
        (
            "fr",
            "40 AU + 3 light hours in km",
            "40 astronomical units + 3 light-hours → kilometers",
        ),
        ("it", "12 in + 1 ft", "12 inches + 1 foot"),
        ("da", "5k in miles", "5 kilometers → miles"),
        ("sl", "ml in 3 cups", "3 US cups → ml"),
        ("id", "60 m h", "60 minutes → hours"),
    ] {
        let a = engine(&[code, "en"], "en").answer(text, &r);
        assert_eq!(a.parsed.unwrap().text, expected, "{code} {text}");
    }
}

#[test]
fn grouping_preserves_the_inner_conversion_before_division() {
    for (code, query) in [
        ("ar", "100 ريال في اليوم بالدولار"),
        ("bs", "100 km/h u mph"),
        ("da", "5 liter på 100 km i mpg"),
        ("lt", "nuo 9 iki 17 valandomis"),
        ("tr", "1 Ocak'tan 3 Ocak'a kadar kaç gün var"),
    ] {
        let e = engine(&[code], code);
        let r = request(code);
        let inner = e.answer(query, &r).parsed.unwrap().text;
        let grouped = e.answer(&format!("({query}) / 528"), &r);
        let explicit = e.answer(&format!("({inner}) / 528"), &r);
        assert!(inner.contains(['→', '←']), "{code} {inner}");
        assert!(!grouped.answers.is_empty(), "{code} {query}");
        assert_eq!(
            grouped.parsed.unwrap().text,
            explicit.parsed.unwrap().text,
            "{code}"
        );
        assert_eq!(grouped.answers, explicit.answers, "{code}");
    }
}

#[test]
fn shared_spellings_respect_case_and_compatible_rate_units() {
    let r = request("en");
    for code in ["be", "kk", "ky", "mn", "ru", "uk"] {
        let e = engine(&[code, "en"], "en");
        for (text, expected) in [("5 Mbar", "5 megabars"), ("10 rad", "10 radians")] {
            assert_eq!(e.answer(text, &r).parsed.unwrap().text, expected, "{code}");
        }
    }
    for code in ["da", "fil", "nb", "sv"] {
        let e = engine(&[code, "en"], "en");
        assert_eq!(
            e.answer("$30/h for 30m in USD", &r).answers[0].text,
            "15.00 USD",
            "{code}"
        );
    }
    let e = engine(&["sl", "en"], "en");
    assert_eq!(e.answer("12 fl oz in ml", &r).answers[0].text, "354.88 mL");
    for codes in [["es", "en"], ["en", "es"]] {
        let e = engine(&codes, "en");
        let a = e.answer("17 hands in m", &r);
        assert_eq!(a.answers.len(), 1);
        assert_eq!(a.answers[0].text, "1.7272 m");
    }
}

#[test]
fn a_preposition_cannot_change_a_symbol_or_rewrite_a_price() {
    use unitcast::Reason;
    let r = request("en");
    for code in ["be", "kk", "ky", "mn", "ru", "uk"] {
        let e = engine(&[code, "en"], "en");
        let a = e.answer("2 PB / 330000000 in MB", &r);
        assert_eq!(a.answers[0].text, "6.06 MB", "{code}");
    }
    for code in ["ca", "it", "lt", "sq"] {
        for active in [[code, "en"], ["en", code]] {
            let e = engine(&active, "en");
            let a = e.answer("5 l at $3600 per troy ounce", &r);
            assert_eq!(
                a.error.map(|e| e.reason),
                Some(Reason::IncompatibleUnits),
                "{active:?}"
            );
        }
    }
    for code in ["da", "is", "lt", "nb", "sv"] {
        let e = engine(&[code, "en"], "en");
        // The connector offers a valid conversion when the other
        // reading cannot be evaluated as a percentage.
        assert_eq!(e.answer("5i%", &r).answers[0].text, "500%", "{code}");
    }
}

#[test]
fn a_local_connector_can_also_be_a_math_symbol() {
    let e = engine(&["en", "nb"], "en");
    let r = request("nb");
    for text in ["500 kr i euro", "kr 100 i euro"] {
        let a = e.answer(text, &r);
        assert!(a.parsed.unwrap().text.contains("NOK"), "{text}");
    }
    let a = e.answer("100 dollar i kroner", &r);
    assert_eq!(a.answers[1].key.as_deref(), Some("SEK"));
    let e = engine(&["en", "rm"], "en");
    let r = request("rm");
    for text in ["rabat 20% sin 80", "rabat da 20% sin 80"] {
        assert_eq!(
            e.answer(text, &r).parsed.unwrap().text,
            "80 − 20% × 80",
            "{text}"
        );
    }
}

#[test]
fn an_incidental_place_prefix_does_not_define_an_unknown_rate_unit() {
    for codes in [["en", "tr"], ["tr", "en"]] {
        let text = "$3 per banana";
        let issue = engine(&codes, "en")
            .answer(text, &request("en"))
            .error
            .unwrap();
        assert_eq!(issue.reason, unitcast::Reason::UnknownWord);
        assert_eq!(issue.span.text(text), Some("banana"));
    }
}

#[test]
fn a_preposition_after_a_discount_can_also_name_the_currency_of_the_price() {
    for (code, text, unit) in [
        ("af", "afslag 20% op 80", "OP"),
        ("nl", "korting 20% op 80", "OP"),
        ("ro", "reducere de 20% din 80", "RSD"),
    ] {
        let a = engine(&["en", code], "en").answer(text, &request(code));
        assert_eq!(a.parsed.unwrap().text, "80 − 20% × 80", "{code}");
        assert!(
            a.menus.iter().any(|m| m
                .options
                .iter()
                .any(|o| o.name == format!("80 {unit} − 20% × 80 {unit}"))),
            "{code} {:?}",
            a.menus
        );
    }
}

#[test]
fn borrowed_prefixes_respect_the_order_of_the_native_symbols() {
    for code in ["uk", "be", "kk", "ky"] {
        for pair in [[code, "en"], ["en", code]] {
            let result = engine(&pair, "en").answer("100 Mb in MB", &request("en"));
            let rows = result
                .answers
                .iter()
                .map(|a| a.text.as_str())
                .collect::<Vec<_>>();
            assert_eq!(rows, ["12.5 MB", "100 Mbit", "11.92 MiB"], "{pair:?}");
        }
    }
}

#[test]
fn a_short_rate_keeps_its_divisor_in_either_language_order() {
    for (code, text) in [
        ("de", "5 m pro s"),
        ("es", "5 m por s"),
        ("ar", "5 أمتار في ث"),
        ("ko", "초당 5 m"),
        ("ja", "秒速5 m"),
        ("ru", "5 м в с"),
    ] {
        for pair in [[code, "en"], ["en", code]] {
            let a = engine(&pair, "en").answer(text, &request("en"));
            assert_eq!(
                a.parsed.map(|p| p.text).as_deref(),
                Some("5 meters/second"),
                "{pair:?} {text}"
            );
        }
    }
}

#[test]
fn a_local_abbreviation_keeps_its_meaning_beside_an_unrelated_language() {
    for (codes, text, line) in [
        (["en", "hu"], "500 Ft-nak a 20%-a", "20% × 500 HUF"),
        (["kk", "en"], "20 C * 2", "20 coulombs × 2"),
        (["ky", "en"], "20 C * 2", "20 coulombs × 2"),
        (["mn", "en"], "20 C * 2", "20 coulombs × 2"),
    ] {
        let a = engine(&codes, "en").answer(text, &request("en"));
        assert_eq!(a.parsed.unwrap().text, line, "{codes:?} {text}");
        if text == "20 C * 2" {
            assert!(
                a.menus
                    .iter()
                    .flat_map(|m| &m.options)
                    .any(|o| o.reading == "1*light-speed^1")
            );
        }
    }
}

#[test]
fn a_secondary_unit_choice_teaches_the_unit_without_voting_for_the_language() {
    let e = engine(&["en"], "en");
    let text = "20 nm";
    let r = answer(&e, text, &[], &[], vec![]);
    let first = answer(&e, text, &[], &[], pick(&r, 0));
    assert_eq!(first.languages, ["en"]);
    let chosen = answer(&e, text, &[], &[], pick(&r, 1));
    assert_eq!(chosen.units, ["nautical-mile"]);
    assert!(chosen.languages.is_empty());
    let later = answer(&e, text, &[("nautical-mile", 1)], &[], vec![]);
    assert_eq!(later.units, ["nanometer"]);
    let twice = answer(&e, text, &[("nautical-mile", 2)], &[], vec![]);
    assert_eq!(twice.units, ["nautical-mile"]);
    let switched = answer(&e, text, &[("nautical-mile", 6)], &[], pick(&r, 0));
    assert_eq!(switched.units, ["nanometer"]);
    assert!(switched.languages.is_empty());
}

#[test]
fn a_conversion_after_a_quotient_or_interval_keeps_its_target() {
    let r = request("en");
    for pair in [["fr", "en"], ["en", "fr"], ["my", "en"], ["en", "my"]] {
        let a = engine(&pair, "en").answer("pi/2 in deg", &r);
        assert_eq!(
            a.answers.first().map(|a| a.text.as_str()),
            Some("90°"),
            "{pair:?}"
        );
    }
    for pair in [["it", "en"], ["en", "it"]] {
        let e = engine(&pair, "en");
        for text in ["Jan 1, 2027 - Jan 1, 2026 in kg", "(9 am to 5 pm) in USD"] {
            let a = e.answer(text, &r);
            assert!(a.error.is_some(), "{pair:?} {text}");
        }
    }
}

#[test]
fn suffixes_compete_with_units_in_every_case_and_history() {
    let e = engine(&["en"], "en");
    for text in ["2m", "2M", "2m * 3", "2m / 4", "2m in ft", "12 m² * 3"] {
        let a = answer(&e, text, &[], &[], vec![]);
        let menu = &a.menus[0];
        assert_eq!(menu.selected, "1*meter^1", "{text}");
        let scale = menu
            .options
            .iter()
            .position(|o| o.reading == "~m=1000000")
            .unwrap();
        let picked = answer(&e, text, &[], &[], pick(&a, scale));
        assert!(picked.error.is_none(), "{text}");
        assert!(picked.menus[0].options.iter().any(|o| o.name == "meters"));
    }
    assert_eq!(
        answer(&e, "5k in miles", &[], &[], vec![]).answers[0].text,
        "3.11 mi"
    );
    assert_eq!(
        answer(&e, "5k in 20 minutes", &[], &[], vec![]).answers[0].text,
        "15 km/h"
    );
    let large = answer(&e, "1e1300 mln", &[], &[], vec![]);
    let product = answer(&e, "1e1300 * 1000000", &[], &[], vec![]);
    assert_eq!(large.answers[0].text, product.answers[0].text);
    let scaled = [("~m=1000000", 8)];
    assert_eq!(
        answer(&e, "2m + 1 cm", &scaled, &[], vec![])
            .parsed
            .unwrap()
            .text,
        "2 meters + 1 centimeter"
    );
    for (text, expected) in [
        ("2m + 10", "2,000,010"),
        ("sqrt(2m)", "1,414.213562"),
        ("5 mil", "5,000,000"),
    ] {
        let r = answer(&e, text, &[("meter", 100)], &[], vec![]);
        assert_eq!(r.answers[0].text, expected, "{text}");
        assert!(r.menus.is_empty());
    }
}

#[test]
fn case_hints_keep_numeric_readings_and_consistent_conversion_targets() {
    let e = engine(&["es"], "en");
    for (text, selected) in [("5 m", "1*meter^1"), ("5 M", "1*nautical-mile^1")] {
        let r = e.answer(text, &request("en"));
        let menu = &r.menus[0];
        assert_eq!(menu.selected, selected, "{text}");
        assert!(menu.options.iter().any(|o| o.reading == "~m=1000000"));
    }
    let a = e.answer("3 m", &request("en"));
    let index = a.menus[0]
        .options
        .iter()
        .position(|o| o.reading == "~m=1000000")
        .unwrap();
    let picked = answer(&e, "3 m", &[], &[], pick(&a, index));
    assert_eq!(a.menus[0].options, picked.menus[0].options);
    let source = e.answer("3 m en cm", &request("en"));
    assert_eq!(source.answers[0].text, "300 cm");
    assert!(source.menus.is_empty());
    let target = e.answer("3 cm en m", &request("en"));
    assert_eq!(target.answers.len(), 1);
    assert_eq!(target.answers[0].text, "0.03 m");
    for (language, implicit, explicit, expected) in [
        ("en", "1 Mm km", "1 Mm in km", "1,000 km"),
        ("es", "1 M km", "1 M en km", "1.852 km"),
    ] {
        let e = engine(&[language], "en");
        for text in [implicit, explicit] {
            assert_eq!(e.answer(text, &request("en")).answers[0].text, expected);
        }
    }
}

#[test]
fn menu_readings_and_the_first_answer_use_the_same_viability_order() {
    let e = engine(&["en"], "en");
    let text = "sqrt(4m * 9m)";
    let a = answer(&e, text, &[], &[], vec![]);
    assert_eq!(a.answers[0].text, "6 m");
    assert_eq!(a.menus.len(), 2);
    for menu in &a.menus {
        let option = menu
            .options
            .iter()
            .find(|o| o.reading == "~m=1000000")
            .unwrap();
        let chosen = Pick {
            start: menu.span.start,
            end: menu.span.end,
            reading: option.reading.clone(),
            default: false,
        };
        let picked = answer(&e, text, &[], &[], vec![chosen]);
        assert_eq!(picked.answers[0].text, "6,000,000");
    }
}

#[test]
fn a_learned_scale_preserves_written_parts_targets_and_language_evidence() {
    let e = engine(&["en"], "en");
    for (query, key, expected) in [
        ("300k f", "~k=1000", "80.33 °F"),
        ("60 m h", "~m=1000000", "1 h"),
        ("40° + 21m in degrees", "~m=1000000", "40.35°"),
        ("40°21m", "~m=1000000", "40.35°"),
        ("1h30m in minutes", "~m=1000000", "90 min"),
        ("1h30m at $20/h", "~m=1000000", "30.00 USD"),
        ("5K in miles", "~k=1000", "3.11 mi"),
    ] {
        for uses in [1, 8, 100] {
            let a = answer(&e, query, &[(key, uses)], &[], vec![]);
            assert_eq!(a.answers[0].text, expected, "{query} {uses}");
        }
    }
    let bilingual = engine(&["en", "id"], "en");
    let query = "2m dollars in euros";
    let a = answer(
        &bilingual,
        query,
        &[("~m=1000000000", 1)],
        &[("id", 1)],
        vec![],
    );
    assert_eq!(a.parsed.unwrap().text, "2,000,000 USD → EUR");
}

#[test]
fn learned_spellings_keep_compatible_conversions_and_their_whole_targets() {
    let e = engine(&["en"], "en");
    for (text, expected) in [
        ("60 m h", "1 h"),
        ("60m s", "3,600 s"),
        ("1.8m ft in", "5 ft 10.87 in"),
        ("90m h min", "1 h 30 min"),
        ("1h30m in minutes", "90 min"),
    ] {
        for (millions, meters) in [(1, 0), (1, 1), (1, 100), (100, 1), (100, 100)] {
            let history = [("~m=1000000", millions), ("meter", meters)];
            let a = answer(&e, text, &history, &[], vec![]);
            assert_eq!(a.answers[0].text, expected, "{text} {history:?}");
        }
    }
}

#[test]
fn reopening_a_saved_rate_keeps_its_units_across_changes_in_history() {
    let e = engine(&["en"], "en");
    let text = "100m in 10s";
    let saved = answer(&e, text, &[], &[], vec![]);
    assert_eq!(saved.answers[0].text, "10 m/s");
    assert!(
        saved
            .readings
            .iter()
            .any(|p| p.default && p.reading == "1*meter^1")
    );
    for uses in [1, 8, 100] {
        let history = [("~m=1000000", 1), ("minute", uses)];
        let reopened = answer(&e, text, &history, &[], saved.readings.clone());
        assert_eq!(reopened.answers[0].text, "10 m/s");
        assert_eq!(reopened.parsed, saved.parsed);
        let edited = answer(&e, "100m + 10", &history, &[], saved.readings.clone());
        assert_eq!(edited.answers[0].text, "100,000,010");
    }
}

#[test]
fn a_written_code_clarifies_its_symbol() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.locale.region = "US".into();
    for (query, expected) in [
        ("$100 USD", "100 USD"),
        ("-$100 USD", "−100 USD"),
        ("100$ USD", "100 USD → USD"),
        ("£50 GBP", "50 GBP"),
        ("¥500 JPY", "500 JPY"),
    ] {
        assert_eq!(
            e.answer(query, &r).parsed.unwrap().text,
            expected,
            "{query}"
        );
    }
}

#[test]
fn a_grouped_operand_keeps_the_successful_reading() {
    let e = engine(&["en"], "en");
    for text in ["(sqrt(4m)) * 2", "sqrt(4m) * 2"] {
        let a = e.answer(text, &request("en"));
        assert_eq!(a.answers[0].text, "4,000");
    }
}

#[test]
fn nested_rates_keep_each_suffix_preference() {
    let e = engine(&["en"], "en");
    for (query, expected) in [
        ("1h at $30/1h30m", "20.00 USD"),
        ("10 km at 5 km/1h30m", "3 h"),
        ("km/h in 90km/1h30m", "60 km/h"),
        ("how many km per hour 90km/1h30m", "60 km/h"),
        ("90km/1h30m in km/h", "60 km/h"),
        ("1h30m / 1 mil in seconds", "0.0054 s"),
    ] {
        let result = answer(&e, query, &[], &[], vec![]);
        assert_eq!(result.answers[0].text, expected, "{query}");
    }
}
