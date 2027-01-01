#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::*;
use unitcast::language_codes;
use unitcast_catalog::Catalog;
use unitcast_parser::{Expr, Operator, Parser, Query};

#[test]
fn both_ends_of_a_yearless_interval_belong_together() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    for date in ["2027-01-10", "2027-04-10", "2027-08-10"] {
        r.now = format!("{date}T12:00:00Z").parse().unwrap();
        for (text, expected) in [
            ("June 15 - March 1 in days", "106 days"),
            ("March 1 to June 15 in days", "106 days"),
            ("January 2 - December 31 in days", "2 days"),
            ("March 1 - February 29 in days", "1 day"),
            ("February 29 - February 28 in days", "1 day"),
            ("January 1, 2026 - January 2, 2027 in days", "−366 days"),
        ] {
            let result = e.answer(text, &r);
            let shown = result.answers.first().map(|a| a.text.as_str());
            assert_eq!(shown, Some(expected), "{date}: {text}, {:?}", result.error);
            let printed = result.parsed.unwrap().text;
            assert_eq!(
                e.answer(&printed, &r).answers[0].text,
                expected,
                "{printed}"
            );
        }
    }
}

#[test]
fn each_calendar_uses_the_same_interval_rule() {
    let catalog = Catalog::load().unwrap();
    let mut failures = vec![];
    for language in language_codes() {
        let data = catalog
            .parser_data(&[language.to_owned()], language)
            .unwrap();
        let month = |m| {
            data.languages[0]
                .calendar
                .months
                .iter()
                .filter(|(_, n)| **n == m)
                .max_by_key(|(name, _)| name.chars().count())
                .unwrap()
                .0
                .clone()
        };
        let text = match language {
            "ja" => "6月15日 - 3月1日".into(),
            "ko" => "6월 15일 - 3월 1일".into(),
            _ => format!("{} 15 - {} 1", month(6), month(3)),
        };
        let r = request(language);
        let query = Query {
            text,
            now: "2027-04-10T12:00:00Z".parse().unwrap(),
            locale: r.locale,
            zone: r.zone,
            zones: r.zones,
            choices: vec![],
            seen: vec![],
            local: Default::default(),
            preferred: Default::default(),
            languages: Default::default(),
        };
        let p = Parser::new(data, unitcast_rules::rules()).unwrap();
        let pair = p.parse(&query).ok().and_then(|parsed| {
            if let Expr::Binary(Operator::Subtract, left, right) = parsed.tree.kind
                && let (Expr::Date(a), Expr::Date(b)) = (left.kind, right.kind)
            {
                return Some((a, b));
            }
            None
        });
        if !pair.is_some_and(|(a, b)| {
            a.year() == b.year() && (a.month(), a.day(), b.month(), b.day()) == (6, 15, 3, 1)
        }) {
            failures.push(format!("{language} {}: {pair:?}", query.text));
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn duration_fields_are_sixtieths_of_the_stated_unit() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (q, expected) in [
        ("7:30 min/mi in km/h", "12.87 km/h"),
        ("10 km at 5:30 min/km in minutes", "55 min"),
        ("25:10 - 9:00 in seconds", "−30,890 s"),
        ("$20/h for 7:45", "155.00 USD"),
        ("1:30 h in minutes", "90 min"),
        ("1:30 min in seconds", "90 s"),
        ("00:00:01.5 h in ms", "1,500 ms"),
    ] {
        let result = e.answer(q, &r);
        let shown = result.answers.first().map(|a| a.text.as_str());
        assert_eq!(shown, Some(expected), "{q}, {:?}", result.error);
    }
}

#[test]
fn weekday_phrases_and_spelled_years_are_not_relative_intervals() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2027-04-12T12:00:00Z".parse().unwrap();
    for (q, expected) in [
        ("next Friday", "April 23, 2027"),
        ("this Friday", "April 16, 2027"),
        ("last Friday", "April 9, 2027"),
        ("2024 June 15", "June 15, 2024"),
        ("15th of June 2024", "June 15, 2024"),
    ] {
        let result = e.answer(q, &r);
        assert!(
            result.answers.iter().any(|a| a.text == expected),
            "{q} gave {:?} {:?}",
            result.parsed,
            result.error
        );
    }
}

#[test]
fn timestamp_markers_never_enter_the_reading_menu() {
    let e = engine(&["en"], "en");
    let r = request("en");
    let answer = e.answer("2027-01-01T00:00:00Z in unix", &r);
    assert_eq!(answer.answers[0].text, "1798761600");
    assert!(answer.menus.is_empty());
    let bad = e.answer("2026-12-30T25:00:00Z in Pacific", &r);
    let error = bad.error.unwrap();
    assert_eq!(error.reason, unitcast::Reason::InvalidNumber);
    assert_eq!((error.span.start, error.span.end), (0, 20));
}

#[test]
fn a_spoken_date_can_anchor_a_relative_duration() {
    let e = engine(&["de"], "en");
    let mut r = request("de");
    r.now = "2027-01-01T12:00:00Z".parse().unwrap();
    for (q, result) in [
        ("heute in 90 Tagen", "April 1, 2027"),
        ("morgen in 90 Tagen", "April 2, 2027"),
    ] {
        let answer = e.answer(q, &r);
        assert!(
            answer.answers.iter().any(|a| a.text == result),
            "{q} gave {:?} {:?}",
            answer.parsed,
            answer.error
        );
    }
    let today = e.answer("heute in 90 Tagen", &r);
    let implied = e.answer("in 90 Tagen", &r);
    assert_eq!(today.parsed.unwrap().text, implied.parsed.unwrap().text);
}

#[test]
fn the_supplied_instant_discards_only_the_fraction_of_a_second() {
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.now = "2027-01-01T12:34:56.789Z".parse().unwrap();
    assert_eq!(
        e.answer("now in unix", &r).answers[0].text,
        r.now.as_second().to_string()
    );
    let relative = e.answer("in 2 hours", &r);
    assert!(relative.parsed.unwrap().text.contains("4:34:56 am"));
    assert!(
        relative
            .answers
            .iter()
            .any(|a| a.text.contains("6:34:56 am"))
    );
}

#[test]
fn unit_after_an_interval_with_minutes_selects_the_result_unit() {
    let e = engine(&["en"], "en");
    let r = request("en");
    assert_eq!(e.answer("9 to 17:30", &r).buttons.unwrap().len(), 10);
    for (q, result) in [
        ("9 to 17:30 h", "8.5 h"),
        ("9:00 to 17:30 min", "510 min"),
        ("from 9 to 17:30 min", "510 min"),
        ("9-17:30 min", "510 min"),
    ] {
        let answer = e.answer(q, &r);
        assert_eq!(
            answer.answers.first().map(|a| a.text.as_str()),
            Some(result),
            "{q} {:?}",
            answer.error
        );
    }
    assert!(e.answer("from 9 to 17 min", &r).error.is_some());
}

#[test]
fn surrounding_words_choose_the_language_for_ambiguous_places() {
    let e = engine(&["de", "en"], "en");
    let r = request("en");
    let answer = e.answer("now in Kathmandu", &r);
    assert!(
        answer.answers[0].text.ends_with(" Kathmandu"),
        "{:?}",
        answer.answers[0]
    );
}
