#![forbid(unsafe_code)]
#![allow(
    clippy::unwrap_used,
    clippy::panic,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects
)]
mod support;
use std::collections::BTreeSet;
use unitcast::{Answer, Engine, Kind, Request, Way, Way::*};
use unitcast_number::{Signed, decimal, integer};

struct Reader {
    engine: Engine,
    request: Request,
}

impl Reader {
    fn new(language: &str) -> Self {
        let mut request = support::request(language);
        request.count = 8;
        request
            .rates
            .values
            .insert("EUR".into(), decimal("0.8").unwrap());
        Self {
            engine: support::engine(&[language, "en"], language),
            request,
        }
    }

    fn rows(&self, query: &str) -> Vec<Answer> {
        let result = self.engine.answer(query, &self.request);
        assert!(!result.answers.is_empty(), "{query}: {:?}", result.error);
        result.answers
    }

    fn main(&self, query: &str) -> Answer {
        self.rows(query).remove(0)
    }

    fn precise(&self, query: &str) -> String {
        self.main(query)
            .precise
            .pop()
            .unwrap_or_else(|| panic!("no precise copy for {query}"))
            .text
    }
}

fn copies(a: &Answer) -> Vec<(Way, &str)> {
    a.copies.iter().map(|c| (c.way, c.text.as_str())).collect()
}

#[test]
fn order_duplicates_and_plain_minus() {
    let en = Reader::new("en");
    for (q, list) in [
        (
            "5000 m in km",
            vec![
                (Number, "5"),
                (WithUnits, "5 km"),
                (WithNames, "5 kilometers"),
            ],
        ),
        (
            "1234 + 0.5",
            vec![(Number, "1234.5"), (Formatted, "1,234.5")],
        ),
        ("2 + 2", vec![(Number, "4")]),
        ("now in unix", vec![(Number, "1798608960")]),
        ("255 in hex", vec![(Number, "ff")]),
        ("1/4 in %", vec![(Number, "25"), (WithUnits, "25%")]),
        (
            "-1234567.891 m in km",
            vec![
                (Number, "-1234.57"),
                (WithUnits, "-1234.57 km"),
                (WithNames, "-1234.57 kilometers"),
                (Formatted, "−1,234.57 km"),
            ],
        ),
        (
            "-5000 m in km",
            vec![
                (Number, "-5"),
                (WithUnits, "-5 km"),
                (WithNames, "-5 kilometers"),
            ],
        ),
        ("2 - 6", vec![(Number, "-4")]),
        (
            "1e30 kg in g",
            vec![
                (Number, "1e33"),
                (WithUnits, "1e33 g"),
                (WithNames, "1e33 grams"),
            ],
        ),
        (
            "1000 EUR in USD",
            vec![
                (Number, "1250.00"),
                (WithUnits, "1250.00 USD"),
                (Formatted, "1,250.00 USD"),
            ],
        ),
        (
            "310 USD/month in USD/day",
            vec![(Number, "10.33"), (WithUnits, "10.33 USD/day")],
        ),
        (
            "176 cm in ft+in",
            vec![
                (WithUnits, "5 ft 9.29 in"),
                (WithNames, "5 feet 9.29 inches"),
            ],
        ),
        (
            "5 km in ft+in",
            vec![
                (WithUnits, "16404 ft 2.39 in"),
                (WithNames, "16404 feet 2.39 inches"),
                (Formatted, "16,404 ft 2.39 in"),
            ],
        ),
        (
            "1 mile in ft+in",
            vec![
                (Number, "5280"),
                (WithUnits, "5280 ft"),
                (WithNames, "5280 feet"),
                (Formatted, "5,280 ft"),
            ],
        ),
    ] {
        assert_eq!(copies(&en.main(q)), list, "{q}");
    }
    let tiny = en.main("1.602176634e-16 J in kJ");
    assert_eq!(tiny.copies[0].text, "1.60218e-19");
    assert_eq!(
        decimal(&tiny.copies[0].text),
        decimal("0.000000000000000000160218")
    );
    assert_eq!(
        copies(&en.main("-176 cm in ft+in"))[0],
        (WithUnits, "-5 ft 9.29 in")
    );
    for query in [
        "8 oz",
        "176 cm",
        "100 eur in dollars",
        "3 pm Portland",
        "100000 km",
        "1 year in months",
    ] {
        for answer in en.rows(query) {
            let mut seen = BTreeSet::new();
            assert!(!answer.copies.is_empty(), "{query}");
            for c in &answer.copies {
                assert!(seen.insert(&c.text), "{query}: {}", c.text);
                assert!(
                    !c.text.contains('(') || c.text == answer.text,
                    "{query}: {}",
                    c.text
                );
            }
        }
    }
}

#[test]
fn localized_names_and_numeric_copies() {
    for (language, examples) in [
        (
            "en",
            vec![
                ("1 US gal in L", "3.79 liters"),
                ("1000 mL in L", "1 liter"),
                ("1 L in US gal", "0.26 US gallons"),
                ("1 AU to c*s", "499 speed of light×seconds"),
                ("100 km/h in m/s", "27.78 meters/second"),
                ("1/(2 s)", "0.5/second"),
                ("176 cm in ft+in", "5 feet 9.29 inches"),
                ("-176 cm in ft+in", "-5 feet 9.29 inches"),
                ("90 min in h+min", "1 hour 30 minutes"),
            ],
        ),
        ("de", vec![("90 min in h", "1,5 Stunden")]),
        ("es", vec![("3500 m en km", "3,5 kilómetros")]),
        ("ar", vec![("21000 م بالكم", "21 كيلومترًا")]),
        (
            "hr",
            vec![
                ("21000 m in km", "21 kilometar"),
                ("22000 m in km", "22 kilometra"),
                ("3200 m in km", "3,2 kilometra"),
                ("3500 m in km", "3,5 kilometara"),
            ],
        ),
    ] {
        let reader = Reader::new(language);
        for (q, expected) in examples {
            let a = reader.main(q);
            let names = a
                .copies
                .iter()
                .filter(|c| c.way == WithNames)
                .map(|c| c.text.as_str())
                .collect::<Vec<_>>();
            assert_eq!(names, [expected], "{language}: {q}");
        }
    }
    for language in ["en", "de", "ko"] {
        let reader = Reader::new(language);
        for q in ["jan 5", "e^(i*pi/2) * 2000", "1/0", "(3 + 4i) km"] {
            let a = reader.main(q);
            assert_eq!(
                copies(&a),
                [(Formatted, a.text.as_str())],
                "{language}: {q}"
            );
        }
        let mark = if language == "de" { "," } else { "." };
        for (q, expected) in [
            ("1234567.891 m in km", "1234.57"),
            ("310 USD/month in USD/day", "10.33"),
            ("176 cm in ft+in", "5 ft 9.29 in"),
            ("1.602176634e-16 J in kJ", "1.60218e-19"),
        ] {
            let answer = reader.main(&q.replace('.', mark));
            assert_eq!(
                answer.copies[0].text,
                expected.replace('.', mark),
                "{language}: {q}"
            );
        }
    }
}

#[test]
fn only_formatted_text_keeps_digit_grouping() {
    let mut en = Reader::new("en");
    for (mark, group) in [
        ('.', Some(',')),
        ('.', Some('’')),
        (',', Some('\u{202f}')),
        (',', Some('\u{a0}')),
        (',', Some('.')),
        ('.', None),
    ] {
        en.request.locale.decimal_separator = mark;
        en.request.locale.group_separator = group;
        let answer = en.main("5 miles in cm");
        let ways = copies(&answer);
        assert_eq!(ways[0], (Number, "804672"));
        assert_eq!(ways[1], (WithUnits, "804672 cm"));
        if let Some(sep) = group {
            assert_eq!(ways[3], (Formatted, format!("804{sep}672 cm").as_str()));
        } else {
            assert_eq!(ways.len(), 3)
        }
    }
}

#[test]
fn moment_date_and_duration_have_different_copy_formats() {
    for lang in ["en", "ar"] {
        let tokyo = Reader::new(lang).main("dec 30 2026 19:50 UTC in Tokyo");
        assert_eq!(
            copies(&tokyo),
            [
                (Formatted, tokyo.text.as_str()),
                (Iso, "2026-12-31T04:50:00+09:00"),
                (IsoUtc, "2026-12-30T19:50:00Z"),
                (Unix, "1798660200")
            ]
        );
    }
    let reader = Reader::new("en");
    for (query, expected) in [
        (
            "dec 30 2026 19:50 UTC in Mumbai",
            "2026-12-31T01:20:00+05:30",
        ),
        (
            "jul 4 2026 12:00 UTC in New York",
            "2026-07-04T08:00:00-04:00",
        ),
        (
            "jan 4 2026 12:00 UTC in New York",
            "2026-01-04T07:00:00-05:00",
        ),
    ] {
        let a = reader.main(query);
        assert_eq!(copies(&a)[1], (Iso, expected));
    }
    for (q, expected) in [
        (
            "jan 1 1850 12:00 UTC in New York",
            vec![Formatted, IsoUtc, Unix],
        ),
        ("dec 30 2026 19:50 UTC in UTC", vec![Formatted, Iso, Unix]),
        (
            "jul 1 1960 12:00 UTC in New York",
            vec![Formatted, Iso, IsoUtc, Unix],
        ),
    ] {
        assert_eq!(
            reader
                .main(q)
                .copies
                .iter()
                .map(|c| c.way)
                .collect::<Vec<_>>(),
            expected,
            "{q}"
        );
    }
    let date = reader.rows("jan 5");
    let row = |kind| copies(date.iter().find(|a| a.kind == kind).unwrap());
    assert_eq!(row(Kind::FromNow), [(Formatted, "in 7 days")]);
    assert_eq!(row(Kind::Unix).len(), 1);
    assert_eq!(
        row(Kind::LocalTime),
        [(Formatted, "January 5, 2027"), (Iso, "2027-01-05")]
    );
}

#[test]
fn precise_copies_end_when_the_number_ends() {
    let reader = Reader::new("en");
    for (q, text) in [
        ("1 mile in km", "1.609344"),
        ("1234567.891 m in km", "1234.567891"),
        ("2^100", "1.267650600228229401496703205376e30"),
        ("-12345/2^12", "-3.013916015625"),
        ("sin(30 deg) * 12345678901234.5678", "6172839450617.2839"),
        ("sqrt(2)^2 * 1234567890123.4567", "2469135780246.9134"),
        ("sin(1e-500) * 1e500 + 1", "2"),
        ("(1 - cos(1e-200)) * 1e400 + 1", "1.5"),
        ("ln(1 + 1e-400) * 1e400 + 1", "2"),
        ("(sqrt(1 + 1e-400) - 1) * 1e400 + 1", "1.5"),
    ] {
        assert_eq!(reader.precise(q), text, "{q}");
    }
    for (q, expected) in [
        ("100!", (1..=100).map(integer).product()),
        ("2^10001", integer(2).pow(10001)),
        ("2^16000", integer(2).pow(16000)),
        ("3^10000 + 1", integer(3).pow(10000) + integer(1)),
        ("1.1^9000", decimal("1.1").unwrap().pow(9000)),
    ] {
        let copy = reader.main(q).precise.pop().unwrap();
        assert_eq!(decimal(&copy.text).unwrap(), expected, "{q}");
        if expected.is_integer() {
            let digits = expected.to_integer().to_string();
            assert_eq!(copy.digits, digits.trim_end_matches('0').len(), "{q}");
        }
    }
    assert_eq!(reader.main("1.5^9999").precise.last().unwrap().digits, 100);
}

#[test]
fn extra_digits_and_the_menu_preview() {
    let reader = Reader::new("en");
    for (q, shorter) in [
        ("sqrt(2)", "1.4142135624"),
        ("-sqrt(2)", "-1.4142135624"),
        ("10 km in miles", "6.2137119224"),
        ("10^6 * sqrt(2)", "1414213.562373095"),
        ("10 + 1/10^9 + 1/10^15", "10.000000001"),
        (
            "sqrt(2) * 10^30",
            "1.4142135623730950488016887242096980785697e30",
        ),
    ] {
        let more = reader.main(q).precise;
        assert_eq!(more.len(), 2, "{q}");
        assert_eq!(more[0].way, Decimals, "{q}");
        assert_eq!(more[0].text, shorter, "{q}");
    }
    for (q, preview) in [
        ("sqrt(2)", "1.414213562373095…"),
        ("e^(-50)", "1.928749847963917…e-22"),
        ("10^21/7", "14285714285714285…"),
        ("1234567.891 m in km", "1234.567891"),
    ] {
        let copy = reader.main(q).precise.pop().unwrap();
        assert_eq!(copy.shown, preview, "{q}");
        assert!(copy.text.starts_with(preview.split('…').next().unwrap()));
    }
    let german = Reader::new("de");
    let more = german.main("-sqrt(2)").precise;
    assert_eq!(more[0].text, "-1,4142135624");
    assert_eq!(more[1].shown, "-1,414213562373095…");
    assert_eq!(more[1].way, Precise);
    assert_eq!(german.precise("1234567,891 m in km"), "1234,567891");
}

#[test]
fn the_menu_offers_only_meaningful_digits() {
    let reader = Reader::new("en");
    for q in [
        "1 mile in km",
        "1234567.891 m in km",
        "2^100",
        "1/3",
        "cos(30 deg)",
        "2 + 1/10^11",
        "sqrt(2)/1000",
        "e^(-50)",
        "1.602176634e-16 J in kJ",
        "10^95/7",
    ] {
        assert_eq!(reader.main(q).precise.len(), 1, "{q}");
    }
    for q in [
        "2 + 2",
        "5000 m in km",
        "sin(30 deg)",
        "sin(pi)",
        "tan(45 deg)",
        "1/4 in %",
        "0.1 + 0.2",
    ] {
        assert!(reader.main(q).precise.is_empty(), "{q}");
    }
    for q in [
        "3 pm Seattle in London",
        "e^(i)",
        "1/0",
        "255/7 in hex",
        "now in unix",
        "176 cm in ft+in",
    ] {
        let a = reader.main(q);
        assert!(!a.may_be_precise, "{q}");
        assert!(a.precise.is_empty(), "{q}");
    }
    assert!(reader.main("sqrt(2)").may_be_precise);
    for q in ["2 + 2", "log(100)", "sin(30 deg)"] {
        assert!(!reader.main(q).has_copy_ways(), "{q}");
    }
    for q in ["1/3", "sqrt(2)", "2^200", "5 m"] {
        assert!(reader.main(q).has_copy_ways(), "{q}");
    }
}

#[test]
fn jumps_need_a_known_side_of_the_boundary() {
    let reader = Reader::new("en");
    for q in [
        "ceil(log(16)/log(2))",
        "ceil(log(16)/log(2)) * sqrt(2)",
        "floor(log(16)/log(2)) * sqrt(2)",
        "round(log(16)/log(2) + 1/2) * sqrt(2)",
        "mod(log(16)/log(2), 2) + sqrt(2)",
        "sign(log(16)/log(2) - 4) + sqrt(2)",
        "ceil(1000 * log(16)/log(2)) / 7",
    ] {
        assert!(reader.main(q).precise.is_empty(), "{q}");
    }
    let known = reader.precise("4 * sqrt(2)");
    for q in [
        "ceil(sqrt(2) * sqrt(8)) * sqrt(2)",
        "floor(8/2) * sqrt(2)",
        "round(8 * cos(60 deg)) * sqrt(2)",
        "ceil(sqrt(10)) * sqrt(2)",
        "round(4.2 m) / 1 m * sqrt(2)",
        "round(3.5) * sqrt(2)",
        "(4 + mod(sqrt(2) * sqrt(8), 2)) * sqrt(2)",
        "floor(4 ft) / 1 ft * sqrt(2)",
    ] {
        assert_eq!(reader.precise(q), known, "{q}");
    }
    for (q, text) in [
        ("floor(log(16)/log(2))", "4"),
        ("mod(log(16)/log(2), 2)", "0"),
        ("sign(sin(45 deg) - cos(45 deg))", "0"),
        ("floor(sin(45 deg) - cos(45 deg))", "0"),
        ("sign(log(16)/log(2) - 4)", "0"),
        ("sign(e^-50)", "1"),
        ("sign(-e^-100)", "−1"),
        ("sign(1 - cos(1e-10))", "1"),
        ("floor(cos(1e-10))", "0"),
        ("ceil(1 + 1e-100)", "2"),
        ("ceil(1 + 1e-400)", "2"),
        ("ceil((1 + 1e-20)^150)", "2"),
        ("ceil(sqrt(4) + 1e-100)", "3"),
        ("ceil((1e40)^(1e-20))", "2"),
        ("mod(720 deg, 1 turn)", "0°"),
        ("mod(400 deg, 1 turn)", "40°"),
    ] {
        let answer = reader.main(q);
        assert_eq!(answer.text, text, "{q}");
        assert!(answer.precise.is_empty(), "{q}");
    }
    assert_eq!(reader.precise("20/3"), reader.precise("floor(20 USD) / 3"));
}

#[test]
fn the_screen_and_the_precise_copy_round_the_same_value() {
    let mut reader = Reader::new("en");
    reader
        .request
        .rates
        .values
        .insert("EUR".into(), decimal("1.23456789").unwrap());
    for q in [
        "sqrt(2)",
        "10 km in miles",
        "100 EUR in USD",
        "1/3 kg in lb",
        "tan(1)",
        "1 rad in deg",
    ] {
        let answer = reader.main(q);
        let text = &answer.copies[0].text;
        let places = text.split_once('.').map_or(0, |(_, f)| f.len());
        let ulp = decimal(&format!("1e-{places}")).unwrap();
        let detailed = decimal(&answer.precise.last().unwrap().text).unwrap();
        assert!((detailed - decimal(text).unwrap()).abs() <= ulp, "{q}");
    }
}
