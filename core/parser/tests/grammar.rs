#![forbid(unsafe_code)]
#![cfg_attr(
    test,
    allow(
        clippy::arithmetic_side_effects,
        clippy::indexing_slicing,
        clippy::unwrap_used,
        clippy::panic
    )
)]
mod support;

use unitcast_parser::*;

fn check(rows: &str) {
    let parser = support::parser();
    let mut failures = Vec::new();
    for row in rows.lines().filter(|row| !row.starts_with("# ")) {
        let (text, expected) = row.split_once('\t').unwrap();
        let mut query = support::query(text);
        let expected = if let Some(expected) = expected.strip_prefix("@comma ") {
            query.locale.decimal_separator = ',';
            query.locale.group_separator = Some('.');
            query.locale.date_order = DateOrder::DayFirst;
            expected
        } else {
            expected
        };
        let printed = support::read(&parser, &query);
        if printed != expected {
            failures.push(format!("{text:?} gave {printed:?}, wanted {expected:?}"));
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}

#[test]
fn query_parser() {
    check(include_str!("cases/query_parser.txt"));
}

use support::*;
use unitcast_number::{CheckedDiv, Zero, decimal, integer};
#[test]
fn dimensions_and_fractions() {
    let half = Fraction::new(3.into(), 6.into());
    let third = Fraction::new(1.into(), 3.into());
    assert_eq!(Fraction::new(2.into(), (-4).into()), -half.clone());
    assert_eq!(Fraction::new((-6).into(), (-3).into()), integer(2));
    assert_eq!(Fraction::new(0.into(), (-7).into()), integer(0));
    assert_eq!(decimal("0.1250").unwrap(), &half * &half * &half);
    assert_eq!(decimal("-1.2e3").unwrap(), integer(-1200));
    assert_eq!(&half + &third, Fraction::new(5.into(), 6.into()));
    assert_eq!(&half - &third, &half * &third);
    assert_eq!(&half / &third, &half * integer(3));
    assert!(half.checked_div(&Fraction::zero()).is_none());
    let a = Dimension::base("stretch");
    let b = Dimension::base("lapse");
    assert_eq!(a.product(&a).product(&a), a.power(&integer(3)));
    assert_eq!(a.product(&b).quotient(&b), a);
    assert_eq!(a.product(&b), b.product(&a));
    assert_eq!(a.quotient(&b), b.quotient(&a).inverse());
    assert_eq!(a.quotient(&a), Dimension::default());
    assert_eq!(a.power(&integer(0)), Dimension::default());
    assert_eq!(a.power(&half).power(&integer(2)), a);
    assert_ne!(a.power(&half), a);
}
#[test]
fn notation() {
    let p = parser();
    for row in include_str!("cases/meaning.tsv").lines() {
        let mut parts = row.split('\t');
        let same = parts.next() == Some("Same");
        let mut nodes = parts.map(|text| p.parse(&query(text)).unwrap().tree);
        assert_eq!(
            nodes.next().unwrap().same_meaning(&nodes.next().unwrap()),
            same,
            "{row}"
        );
    }
}
#[test]
fn token_boundaries() {
    let p = parser();
    for row in include_str!("cases/lexing.tsv").lines() {
        let mut parts = row.split('\t');
        let locale = parts.next().unwrap();
        let mut q = query(parts.next().unwrap());
        match locale {
            "TinyWorld.commaLocale" | "spaces" => {
                q.locale.decimal_separator = ',';
                q.locale.group_separator = Some(if locale == "spaces" { '\u{a0}' } else { '.' });
            }
            "pairs" => q.locale.pairs = true,
            _ => (),
        }
        let tokens = p.tokens(&q).unwrap();
        let description = tokens
            .iter()
            .map(|t| format!("{}({})", t.kind.name(), t.text))
            .collect::<Vec<_>>()
            .join(" ");
        assert_eq!(description, parts.next().unwrap(), "{row}");
    }
    let tokens = p.tokens(&query("  12 wum\u{a0}(3")).unwrap();
    assert_eq!(
        tokens
            .iter()
            .map(|t| (t.span.start, t.span.end, t.space))
            .collect::<Vec<_>>(),
        [(2, 4, true), (5, 8, true), (9, 10, true), (10, 11, false)]
    );
    for (text, start, end) in [
        ("log_1.2.3(5)", 3, 9),
        ("1,00,000", 0, 8),
        ("1,23 + 1.2.3", 0, 4),
        ("+ 1.2.3", 2, 7),
        ("0b102", 0, 5),
        ("0x", 0, 2),
        ("1e99999999", 0, 10),
        ("q²²²²²²²²²²²²", 1, 13),
    ] {
        assert_eq!(
            p.tokens(&query(text)).unwrap_err(),
            ParseError {
                reason: Reason::InvalidNumber,
                span: Span { start, end }
            },
            "{text}"
        );
    }
    for (text, key) in [
        (" blorp ", "blorp"),
        ("blorp  zink", "blorp zink"),
        ("blorp\tzink", "blorp zink"),
        ("blorp\u{a0}zink", "blorp zink"),
        ("blorp−zink", "blorp-zink"),
        ("zk²", "zk2"),
        (" ", ""),
        ("", ""),
    ] {
        assert_eq!(phrase_key(text), key);
    }
    assert_eq!(folded_key("q\u{200d}v\u{200c}"), "qv");
}
#[test]
fn construction_and_limits() {
    let p = parser();
    for text in ["(".repeat(500), "2^".repeat(499) + "2", " ".repeat(20_001)] {
        assert_eq!(
            p.parse(&query(&text)).unwrap_err().reason,
            Reason::TooComplex
        );
    }
    assert!(p.parse(&query(&("1+".repeat(499) + "1"))).is_ok());
    let mut d = data();
    d.languages[0].roles.push(RoleWord {
        phrase: "becomes".into(),
        role: "become".into(),
        ..Default::default()
    });
    let rule = Rule::new("become", &["become"]).conversion("become");
    assert!(Parser::new(d.clone(), vec![]).is_err());
    assert!(Parser::new(d.clone(), vec![rule.clone(), rule.clone()]).is_err());
    assert_eq!(
        read(
            &Parser::new(d, vec![rule]).unwrap(),
            &query("5 blips becomes blips")
        ),
        "5 blips → blips"
    );
    let mut d = data();
    d.circular = "zork".into();
    assert!(Parser::new(d, vec![]).is_err());
    for factors in [vec![], vec![("blip".into(), 0)]] {
        let mut d = data();
        d.spellings[0].reading.factors = factors;
        assert!(Parser::new(d, vec![]).is_err());
    }
}
#[test]
fn scores() {
    let mut d = data();
    d.units.insert(
        "bloop".into(),
        CatalogUnit {
            id: "bloop".into(),
            dimension: Dimension::base("stretch"),
            ..Default::default()
        },
    );
    for (text, id) in [
        ("Bz", "blip"),
        ("bz", "zork"),
        ("Qv", "blip"),
        ("Q", "blip"),
        ("Q/", "blip"),
        ("qw", "zork"),
        ("QW", "blip"),
        ("Vv", "blip"),
        ("Vv", "zork"),
        ("wum", "whirl"),
        ("wum", "blip"),
        ("wum", "bloop"),
        ("blip·zork", "blip"),
        ("great  zork", "zork"),
        ("blip", "zork"),
        ("dax", "blip"),
        ("dax", "zork"),
        ("dax", "whirl"),
    ] {
        let mut sp = spelling(text, id);
        sp.case_sensitive = text.starts_with('Q');
        sp.unlikely = text == "Vv" && id == "blip";
        if id == "bloop" {
            sp.regions.push("XX".into());
        }
        d.spellings.push(sp);
    }
    let p = Parser::new(d, vec![]).unwrap();
    let list = |text: &str, id: &str, uses: f64| {
        let mut q = query(text);
        q.preferred
            .insert(Reading::Unit(UnitReading::single(id)), uses);
        p.spellings(text, &q)
            .into_iter()
            .map(|s| s.reading.factors[0].0.as_str())
            .collect::<Vec<_>>()
            .join(" ")
    };
    for (text, id, uses, expected) in [
        ("Bz", "", 0., "blip zork"),
        ("bz", "", 0., "zork blip"),
        ("BZ", "", 0., "blip zork"),
        ("qv", "", 0., "blip"),
        ("Qw", "", 0., "zork blip"),
        ("QW", "", 0., "blip zork"),
        ("q", "", 0., "blip"),
        ("q/", "", 0., ""),
        ("Vv", "blip", 10.4, "zork blip"),
        ("Vv", "blip", 10.6, "blip zork"),
        ("wum", "", 0., "whirl bloop blip"),
        ("blip*zork", "", 0., "blip"),
        ("great zork", "", 0., "zork"),
        ("blip", "zork", 1.4, "blip zork"),
        ("blip", "zork", 1.6, "zork blip"),
        ("dax", "zork", 1.4, "blip zork whirl"),
        ("dax", "zork", 1.6, "zork blip whirl"),
        ("dax", "whirl", 0.4, "blip zork whirl"),
        ("dax", "whirl", 0.6, "blip whirl zork"),
        ("dax", "whirl", 2.1, "whirl blip zork"),
    ] {
        assert_eq!(list(text, id, uses), expected, "{text}");
    }
    let mut q = query("wum");
    q.locale.region = "YY".into();
    assert_eq!(
        p.spellings("wum", &q)[1].reading,
        UnitReading::single("blip")
    );
    q.local.insert(Reading::Unit(UnitReading::single("bloop")));
    assert_eq!(
        p.spellings("wum", &q)[1].reading,
        UnitReading::single("bloop")
    );
}
#[test]
fn source_spans() {
    let p = parser();
    let node = p.parse(&query(" 5 blips/zork * ( 3 + 4 )")).unwrap().tree;
    assert_eq!(node.span, Span { start: 1, end: 23 });
    let Expr::Binary(_, left, right) = node.kind else {
        panic!()
    };
    assert_eq!(left.span, Span { start: 1, end: 13 });
    assert_eq!(right.span, Span { start: 18, end: 23 });
    let Expr::Quantity(n, units) = left.kind else {
        panic!()
    };
    assert_eq!(n.span, Span { start: 1, end: 2 });
    assert_eq!(units[0].span, Span { start: 3, end: 8 });
    assert_eq!(units[1].span, Span { start: 9, end: 13 });
    let q = query("¤5+3 blips");
    let line = p.print(&p.parse(&q).unwrap().tree, &q.locale, &World);
    assert_eq!(
        line.segments
            .iter()
            .map(|s| (
                s.printed.text(&line.text).unwrap(),
                s.source.text(&q.text).unwrap()
            ))
            .collect::<Vec<_>>(),
        [("5", "5"), ("blips", "¤"), ("3", "3"), ("blips", "blips")]
    );
}
#[test]
fn angles() {
    let p = parser();
    let choice = Reading::Unit(UnitReading::single("twirl"));
    for (text, span, expected) in [
        ("sine(1)", None, "sine(1 twirl)"),
        ("sine(pi / 2)", None, "sine((pi ÷ 2) whirls)"),
        ("sine(pi)", Some((0, 4)), "sine(pi twirls)"),
        ("sine(1 whirl)", None, "sine(1 whirl)"),
        ("arcsine(1)", None, "arcsine(1)"),
        ("arcsine(1) + 1", None, "(arcsine(1) → twirls) + 1"),
        ("arcsine(1) / pi", None, "(arcsine(1) → whirls) ÷ pi"),
        ("5 -> twirls", None, "5 whirls → twirls"),
        ("5 -> twirls", Some((1, 1)), "5 twirls → twirls"),
    ] {
        let mut q = query(text);
        q.preferred.insert(choice.clone(), 2.);
        if let Some((start, end)) = span {
            q.choices.push(ReadingChoice {
                span: Span { start, end },
                reading: choice.clone(),
            });
        }
        assert_eq!(read(&p, &q), expected);
        let words = p.parse(&q).unwrap().ambiguous_words;
        if matches!(text, "sine(1 whirl)" | "arcsine(1)") {
            assert!(words.is_empty())
        } else {
            assert_eq!(words[0].options.len(), 2)
        }
    }
}
#[test]
fn line_format() {
    let p = parser();
    let number = |digits: &str| Node {
        span: Span::default(),
        kind: Expr::Number(decimal(digits).unwrap(), None),
    };
    let print = |kind, full| {
        let mut q = query("");
        q.locale.hour24 = full;
        p.print(
            &Node {
                span: Span::default(),
                kind,
            },
            &q.locale,
            &World,
        )
        .text
    };
    let zone = NamedZone {
        source: None,
        id: "away".into(),
        name: "far away".into(),
    };
    let moment = Expr::Moment(jiff::civil::date(2026, 2, 3).at(0, 5, 0, 0), zone.clone());
    assert_eq!(
        print(moment.clone(), false),
        "Dua 3, 2026, 12:05 early far away"
    );
    assert_eq!(
        print(
            Expr::AtZone(
                Box::new(Node::new(moment.clone(), Span::default())),
                zone.clone()
            ),
            true
        ),
        "Dua 3, 2026, 0:05 far away in region far away"
    );
    assert_eq!(print(moment, true), "Dua 3, 2026, 0:05 far away");
    let time = Expr::SourceZone(
        Box::new(Node::new(
            Expr::Time(jiff::civil::time(13, 2, 3, 250_000_000)),
            Span::default(),
        )),
        zone.clone(),
    );
    assert_eq!(print(time.clone(), false), "1:02:03 late far away");
    assert_eq!(print(time, true), "13:02:03 far away");
    for (target, expected) in [
        (Target::Date, "5 → date"),
        (Target::Time, "5 → clock"),
        (Target::Percent, "5 → %"),
        (Target::NumberBase(7), "5 → base 7"),
        (Target::Timestamp, "5 → unix"),
    ] {
        assert_eq!(
            print(Expr::Convert(Box::new(number("5")), target, false), false),
            expected
        )
    }
    assert_eq!(print(number("1.25e6").kind, false), "1,250,000");
    assert_eq!(print(number("1e500").kind, false), "1e500");
    for (text, expected) in [
        ("9999", "9999"),
        ("12345.6789", "12,345.6789"),
        ("12345678 blips", "12,345,678 blips"),
        ("1e30", "1e30"),
        ("root(12345678)", "root(12345678)"),
        ("biggest(10000; 5)", "biggest(10000, 5)"),
        ("(5+5)/(5+5)", "(5 + 5) ÷ (5 + 5)"),
        ("5-(5+5)", "5 − (5 + 5)"),
        ("(5+5) blips", "(5 + 5) blips"),
    ] {
        assert_eq!(read(&p, &query(text)), expected);
        assert_eq!(read(&p, &query(expected)), expected);
    }
}

#[test]
fn repeated_numeric_separators_keep_the_whole_invalid_literal() {
    let p = parser();
    for (text, start, end) in [
        ("1..5", 0, 4),
        ("5 + 9..81", 4, 9),
        ("1,,5", 0, 4),
        ("2.,.,3", 0, 6),
        ("5..4e-10", 0, 8),
    ] {
        assert_eq!(
            p.tokens(&query(text)).unwrap_err(),
            ParseError {
                reason: Reason::InvalidNumber,
                span: Span { start, end }
            },
            "{text}"
        );
    }
}

#[test]
fn supplementary_digits_preserve_source_positions() {
    let p = parser();
    let text = " 𝟚𝟝 + 𝟜 wum";
    let inputs = p.tokens(&query(text)).unwrap();
    assert_eq!(inputs[0].value(), Some(&integer(25)));
    assert_eq!(inputs[2].value(), Some(&integer(4)));
    for (token, source) in inputs.iter().zip(["𝟚𝟝", "+", "𝟜", "wum"]) {
        assert_eq!(token.span.text(text), Some(source));
    }
    let broken = "𝟚𝟝 + 𝟜..7";
    assert_eq!(
        p.tokens(&query(broken)).unwrap_err().span.text(broken),
        Some("𝟜..7")
    );
}

#[test]
fn cancellation_applies_to_one_query_and_its_remaining_readings() {
    use std::sync::{
        Arc,
        atomic::{AtomicBool, Ordering},
    };

    let parser = support::parser();
    let stop = Arc::new(AtomicBool::new(false));
    let mut query = support::query("2 + 3");
    query.cancelled = Some(stop.clone());
    let analysis = parser.analyze(&query).unwrap();
    stop.store(true, Ordering::Relaxed);
    for failure in [
        analysis.read(),
        analysis.with_choices(vec![]),
        parser.parse(&query),
    ] {
        assert_eq!(failure.err().map(|e| e.reason), Some(Reason::TooComplex));
    }
    assert_eq!(support::read(&parser, &support::query("2 + 3")), "2 + 3");
}
