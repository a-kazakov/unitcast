#![forbid(unsafe_code)]
#![allow(
    clippy::unwrap_used,
    clippy::panic,
    clippy::indexing_slicing,
    clippy::arithmetic_side_effects
)]
#[path = "support/batches.rs"]
mod batches;
mod support;
use std::collections::BTreeSet;
use unitcast::{Answer, Engine, Kind, Request, Way, Way::*};
use unitcast_number::{Fraction, Signed, decimal, integer};
use unitcast_number::{ToPrimitive, Zero};

struct Reader {
    engine: Engine,
    request: Request,
}

impl Reader {
    fn new(language: &str) -> Self {
        let mut request = support::request(language);
        request.count = 8;
        std::sync::Arc::make_mut(&mut request.rates)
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
            .precise()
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
        ("5000 m in km", vec![(Number, "5"), (WithUnits, "5 km")]),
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
                (Formatted, "−1,234.57 km"),
            ],
        ),
        ("-5000 m in km", vec![(Number, "-5"), (WithUnits, "-5 km")]),
        ("2 - 6", vec![(Number, "-4")]),
        (
            "1e30 kg in g",
            vec![(Number, "1e33"), (WithUnits, "1e33 g")],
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
        ("176 cm in ft+in", vec![(WithUnits, "5 ft 9.29 in")]),
        (
            "5 km in ft+in",
            vec![
                (WithUnits, "16404 ft 2.39 in"),
                (Formatted, "16,404 ft 2.39 in"),
            ],
        ),
        (
            "1 mile in ft+in",
            vec![
                (Number, "5280"),
                (WithUnits, "5280 ft"),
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
fn parsed_names_follow_the_quantity() {
    for (language, cases) in [
        (
            "en",
            vec![
                ("3.79 L", "3.79 liters"),
                ("1 L", "1 liter"),
                ("0.26 US gal", "0.26 US gallons"),
                ("27.78 m/s", "27.78 meters/second"),
                ("1250 USD", "1250 USD"),
            ],
        ),
        ("de", vec![("1,5 h", "1,5 Stunden")]),
        ("es", vec![("3,5 km", "3,5 kilómetros")]),
        ("ar", vec![("21 كم", "21 كيلومترًا")]),
        (
            "hr",
            vec![
                ("21 km", "21 kilometar"),
                ("22 km", "22 kilometra"),
                ("3,2 km", "3,2 kilometra"),
                ("3,5 km", "3,5 kilometara"),
            ],
        ),
    ] {
        let reader = Reader::new(language);
        for (q, expected) in cases {
            let a = reader.engine.answer(q, &reader.request);
            assert_eq!(a.parsed.unwrap().text, expected, "{language}: {q}");
        }
    }
}

#[test]
fn localized_numeric_copies() {
    for language in ["en", "de", "ko"] {
        let reader = Reader::new(language);
        let comma = reader.request.locale.group_separator.unwrap();
        for (q, expected) in [
            (
                "e^(i*pi/2) * 2000",
                vec![
                    (Number, "2000i".to_owned()),
                    (Formatted, format!("2{comma}000i")),
                ],
            ),
            ("1/0", vec![(Formatted, "∞".to_owned())]),
            ("(3 + 4i) km", vec![(WithUnits, "(3 + 4i) km".to_owned())]),
            ("(3 - 4i)", vec![(Number, "3 - 4i".to_owned())]),
        ] {
            let list = expected.iter().map(|(way, text)| (*way, text.as_str()));
            assert_eq!(
                copies(&reader.main(q)),
                list.collect::<Vec<_>>(),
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
            assert_eq!(ways[2], (Formatted, format!("804{sep}672 cm").as_str()));
        } else {
            assert_eq!(ways.len(), 2)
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
    assert_eq!(row(Kind::FromNow), [(WithUnits, "in 7 days")]);
    assert_eq!(
        row(Kind::LocalTime),
        [
            (Formatted, "January 5, 2027"),
            (Formatted, "Tuesday, January 5, 2027"),
            (Iso, "2027-01-05")
        ]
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
        let copy = reader.main(q).precise().pop().unwrap();
        assert_eq!(decimal(&copy.text).unwrap(), expected, "{q}");
        if expected.is_integer() {
            let digits = expected.to_integer().to_string();
            assert_eq!(copy.digits, digits.trim_end_matches('0').len(), "{q}");
        }
    }
    assert_eq!(
        reader.main("1.5^9999").precise().last().unwrap().digits,
        100
    );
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
        let more = reader.main(q).precise();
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
        let copy = reader.main(q).precise().pop().unwrap();
        assert_eq!(copy.shown, preview, "{q}");
        assert!(copy.text.starts_with(preview.split('…').next().unwrap()));
    }
    let german = Reader::new("de");
    let more = german.main("-sqrt(2)").precise();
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
        assert_eq!(reader.main(q).precise().len(), 1, "{q}");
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
        assert!(reader.main(q).precise().is_empty(), "{q}");
    }
    for q in ["3 pm Seattle in London", "1/0", "now in unix"] {
        let a = reader.main(q);
        assert!(!a.may_be_precise, "{q}");
        assert!(a.precise().is_empty(), "{q}");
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
        assert!(reader.main(q).precise().is_empty(), "{q}");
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
        assert!(answer.precise().is_empty(), "{q}");
    }
    assert_eq!(reader.precise("20/3"), reader.precise("floor(20 USD) / 3"));
}

#[test]
fn the_screen_and_the_precise_copy_round_the_same_value() {
    let mut reader = Reader::new("en");
    std::sync::Arc::make_mut(&mut reader.request.rates)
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
        let detailed = decimal(&answer.precise().last().unwrap().text).unwrap();
        assert!((detailed - decimal(text).unwrap()).abs() <= ulp, "{q}");
    }
}

#[test]
fn every_rounded_number_of_an_answer_has_more_digits() {
    let reader = Reader::new("en");
    for (query, row, decimals, precise) in [
        ("sqrt(85)", 0, "9.2195444573", "9.219544457292887…"),
        (
            "9 + 2i",
            1,
            "9.2195444573 ∠ 12.5288077092°",
            "9.219544457292887… ∠ 12.52880770915151…°",
        ),
        ("e^(i*pi/3)", 0, "", "0.5 + 0.866025403784438…i"),
        (
            "(sqrt(2) + 2i) m",
            0,
            "(1.4142135624 + 2i) m",
            "(1.414213562373095… + 2i) m",
        ),
        ("-i * sqrt(2)", 0, "-1.4142135624i", "-1.414213562373095…i"),
        (
            "-176 cm in ft+in",
            0,
            "-5 ft 9.2913385827 in",
            "-5 ft 9.291338582677165… in",
        ),
        (
            "1 day + 3599.99999999 s in d+h+min",
            0,
            "1 day 59.9999999998 min",
            "1 day 59.99999999983333… min",
        ),
        (
            "1 day + 7199.99999999 s in d+h+min",
            0,
            "1 day 1 h 59.9999999998 min",
            "1 day 1 h 59.99999999983333… min",
        ),
        (
            "5 rad in deg+arcmin",
            0,
            "286° 28.7338539247′",
            "286° 28.73385392469626…′",
        ),
        (
            "jan 5 2035 3 pm",
            3,
            "in 8.0239041096 yr",
            "in 8.023904109589041… yr",
        ),
        ("255/7 in hex", 0, "", "24.6db6db6db6db6d…"),
    ] {
        let answer = reader.rows(query).swap_remove(row);
        let list = answer.precise();
        let shown = |way| {
            list.iter()
                .find(|c| c.way == way)
                .map_or("", |c| c.shown.as_str())
        };
        assert_eq!(
            (shown(Decimals), shown(Precise)),
            (decimals, precise),
            "{query}"
        );
        assert!(
            list.iter().all(|c| c.way != Precise || c.digits > 20),
            "{query}"
        );
        assert_eq!(answer.has_copy_ways(), !list.is_empty(), "{query}");
    }
    for (query, row) in [
        ("e^(i*pi/3)", 1),
        ("3 + 4i", 0),
        ("5.25 ft in ft+in", 0),
        ("in 7 days", 0),
    ] {
        assert!(reader.rows(query)[row].precise().is_empty(), "{query}");
    }
    let exact = |query: &str| {
        let forms = reader.rows(query).into_iter().map(|a| {
            let copy = a.copies.into_iter().find(|c| c.way == Exact)?;
            assert_eq!(copy.text, a.exact?.number.replace('−', "-"));
            Some(format!("{} {}", copy.text, a.unit))
        });
        forms.flatten().collect::<Vec<_>>()
    };
    assert_eq!(exact("45 deg"), ["π/4 rad"]);
}

/// The numbers in a text that a user can copy.
fn numbers(text: &str) -> Vec<Fraction> {
    let mut list = vec![];
    let mut rest = text;
    while let Some(start) = rest.find(|c: char| c.is_ascii_digit()) {
        let negative = rest[..start].ends_with('-');
        let tail = &rest[start..];
        let is_part = |c: char| c.is_ascii_digit() || c == '.';
        let mut end = tail.find(|c| !is_part(c)).unwrap_or(tail.len());
        if let Some(power) = tail[end..].strip_prefix('e') {
            let digits = power.strip_prefix('-').unwrap_or(power);
            let size = digits
                .find(|c: char| !c.is_ascii_digit())
                .unwrap_or(digits.len());
            if size > 0 {
                end = tail.len() - digits.len() + size;
            }
        }
        let size = decimal(&tail[..end]).unwrap();
        list.push(if negative { -size } else { size });
        rest = &tail[end..];
    }
    list
}

fn near(a: &[Fraction], b: &[Fraction], digits: u32) -> bool {
    let scale = integer(10).pow(digits as i32);
    a.len() == b.len()
        && a.iter()
            .zip(b)
            .all(|(a, b)| (a - b).abs() * &scale <= b.abs().max(integer(1)))
}

/// What is wrong with the longer copies of a rounded `answer`. Each one shows the numbers of the
/// screen with more digits, and typed again it is the same amount.
fn problem(reader: &Reader, query: &str, answer: &Answer) -> Option<String> {
    let copies = answer.precise();
    let Some(longest) = copies.last() else {
        return Some("no precise copy".to_owned());
    };
    if matches!(answer.kind, Kind::Digits) {
        return None;
    }
    let known = numbers(&longest.text);
    for copy in std::iter::once(&answer.copies[0]).chain(&copies) {
        let digits = if copy.way == Decimals {
            // Ten places are fewer digits of a number below one.
            let small = known.iter().filter(|n| !n.is_zero()).map(|n| n.abs()).min();
            let size = small.and_then(|n| n.to_f64()).unwrap_or(1_f64).min(1.);
            (9_f64 + size.log10().floor()).max(2.) as u32
        } else if copy.way == Precise {
            90
        } else {
            2
        };
        if numbers(&copy.text).len() == known.len() && !near(&numbers(&copy.text), &known, digits) {
            return Some(format!("{} is not {}", copy.text, longest.text));
        }
        // No query has the polar form, and a number without its unit says nothing new.
        if copy.text.contains('∠') || copy.way == Number || decimal(&copy.text).is_ok() {
            continue;
        }
        let typed = reader.engine.answer(&copy.text, &reader.request);
        let Some(first) = typed.answers.first() else {
            return Some(format!("{}: {:?}", copy.text, typed.error));
        };
        let same = match answer.kind {
            Kind::FromNow => true,
            _ if answer.kind == Kind::Combined || first.key != answer.key => {
                // The same unit among the answers to the query, or for a target to the longest copy.
                let others = [query, longest.text.as_str()].map(|q| reader.rows(q));
                let row = others.iter().flatten().find(|a| a.key == first.key);
                near(
                    &numbers(&digits_of(first)),
                    &numbers(&digits_of(row.unwrap())),
                    digits,
                )
            }
            _ => near(&numbers(&digits_of(first)), &known, digits),
        };
        if !same {
            return Some(format!("{} is read as {}", copy.text, first.text));
        }
    }
    None
}

fn digits_of(answer: &Answer) -> String {
    let precise = answer.precise();
    precise.last().unwrap_or(&answer.copies[0]).text.clone()
}

#[test]
fn longer_copies_of_all_recorded_answers_are_read_as_the_same_value() {
    let queries = include_str!("../../data/corpus/corpus.jsonl")
        .lines()
        .map(|line| {
            serde_json::from_str::<serde_json::Value>(line).unwrap()["query"]
                .as_str()
                .unwrap()
                .to_owned()
        })
        .collect::<BTreeSet<_>>()
        .into_iter()
        .collect::<Vec<_>>();
    let results = batches::run(&queries, 24, |batch| {
        let reader = Reader::new("en");
        let mut checked = 0;
        let mut problems = vec![];
        for query in batch {
            let answers = reader.engine.answer(query, &reader.request).answers;
            for answer in answers.iter().filter(|a| a.rounded_at.is_some()) {
                checked += 1;
                if let Some(problem) = problem(&reader, query, answer) {
                    problems.push(format!("{query} | {} | {problem}", answer.text));
                }
            }
        }
        (checked, problems)
    });
    let problems = results.iter().flat_map(|(_, p)| p).collect::<Vec<_>>();
    assert!(problems.is_empty(), "{}: {problems:#?}", problems.len());
    assert!(results.iter().map(|(n, _)| n).sum::<usize>() > 4000);
}

#[test]
fn longer_copies_can_be_typed_in_every_language() {
    let codes = unitcast::language_codes().collect::<Vec<_>>();
    let problems = batches::run(&codes, 24, |batch| {
        let mut problems = vec![];
        for code in batch {
            let mut request = support::request(code);
            request.locale.decimal_separator = '.';
            request.locale.group_separator = None;
            let typed = Reader {
                engine: support::engine(&["en", code], code),
                request,
            };
            for query in [
                "176 cm in ft+in",
                "100000 s / 7 in d+h+min",
                "(1 + 2i) km / 3",
            ] {
                let answer = typed.main(query);
                for copy in answer.precise() {
                    let result = typed.engine.answer(&copy.text, &typed.request);
                    if result.answers.is_empty() {
                        problems.push(format!("{code} {}: {:?}", copy.text, result.error));
                    }
                }
                assert!(!answer.precise().is_empty(), "{code} {query}");
            }
        }
        problems
    });
    let problems = problems.concat();
    assert!(problems.is_empty(), "{}: {problems:#?}", problems.len());
}
