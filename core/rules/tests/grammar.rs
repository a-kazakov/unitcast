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
fn period() {
    check(include_str!("cases/period.txt"));
}

#[test]
fn rate() {
    check(include_str!("cases/rate.txt"));
}

#[test]
fn share() {
    check(include_str!("cases/share.txt"));
}

#[test]
fn change() {
    check(include_str!("cases/change.txt"));
}

#[test]
fn readings() {
    check(include_str!("cases/readings.txt"));
}

#[test]
fn word_order() {
    check(include_str!("cases/word_order.txt"));
}

#[test]
fn adjacent_target() {
    check(include_str!("cases/adjacent_target.txt"));
}

#[test]
fn article() {
    check(include_str!("cases/article.txt"));
}

#[test]
fn at() {
    check(include_str!("cases/at.txt"));
}

#[test]
fn by() {
    check(include_str!("cases/by.txt"));
}

#[test]
fn choose() {
    check(include_str!("cases/choose.txt"));
}

#[test]
fn conversion() {
    check(include_str!("cases/conversion.txt"));
}

#[test]
fn implicit_amount_covers_its_compound_unit() {
    let parser = support::parser();
    let query = support::query("blip/zork in bloops/zorklet");
    let parsed = parser.parse(&query).unwrap();
    let line = parser.print(&parsed.tree, &query.locale, &support::World);
    assert_eq!(line.segments[0].source, Span { start: 0, end: 9 });
    assert_eq!(line.segments[1].source, Span { start: 0, end: 4 });
    assert_eq!(line.segments[2].source, Span { start: 5, end: 9 });
}

#[test]
fn date() {
    check(include_str!("cases/date.txt"));
}

#[test]
fn shifted_clock() {
    check(include_str!("cases/shifted_clock.txt"));
}

#[test]
fn time() {
    check(include_str!("cases/time.txt"));
}

#[test]
fn interval() {
    check(include_str!("cases/interval.txt"));
}

#[test]
fn into() {
    check(include_str!("cases/into.txt"));
}

#[test]
fn lasting() {
    check(include_str!("cases/for.txt"));
}

#[test]
fn mixed_number() {
    check(include_str!("cases/mixed_number.txt"));
}

#[test]
fn modulo() {
    check(include_str!("cases/modulo.txt"));
}

#[test]
fn neighbour() {
    check(include_str!("cases/neighbour.txt"));
}

#[test]
fn number_word() {
    check(include_str!("cases/number_word.txt"));
}

#[test]
fn numeral_base() {
    check(include_str!("cases/notation.txt"));
    check(include_str!("cases/numeral_base.txt"));
}

#[test]
fn over() {
    check(include_str!("cases/over.txt"));
}

#[test]
fn per() {
    check(include_str!("cases/per.txt"));
}

#[test]
fn percent() {
    check(include_str!("cases/percent.txt"));
}

#[test]
fn relative() {
    check(include_str!("cases/relative.txt"));
}

#[test]
fn than() {
    check(include_str!("cases/than.txt"));
}

#[test]
fn unit_list() {
    check(include_str!("cases/unit_list.txt"));
}
use support::*;
use unitcast_number::integer;
#[test]
fn units_and_signs() {
    let p = parser();
    for way in [
        "bloops + blips",
        "bloops+blips",
        "bloops, blips",
        "bloops:blips",
        "bloops blips",
        "bloops and blips",
        "bloops, and blips",
        "bloops + in",
        "bloops in",
    ] {
        for word in ["in ", "to ", "into ", "→ ", ""] {
            assert_eq!(
                read(&p, &query(&format!("5 blorps {word}{way}"))),
                "5 blorps → bloops + blips"
            );
        }
    }
}
#[test]
fn rule_registration() {
    let rules = unitcast_rules::rules();
    assert_eq!(rules.len(), 27);
    assert_eq!(
        rules
            .iter()
            .map(|rule| rule.id)
            .collect::<std::collections::BTreeSet<_>>()
            .len(),
        rules.len()
    );
}
#[test]
fn choices_and_habits() {
    let p = parser();
    let options = |text: &str| p.parse(&query(text)).unwrap().ambiguous_words;
    let heavy = Reading::Unit(UnitReading::single("heavy-dax"));
    let wet = Reading::Unit(UnitReading::single("wet-dax"));
    for (text, len) in [
        ("8 swig * 2", 0),
        ("8 dax", 1),
        ("8 dax in dollops", 0),
        ("8 dax + 3 dax", 2),
        ("8 dax * (3 dax + 2 dollops)", 1),
        ("now in twin", 1),
        ("now in twin, down", 0),
        ("9:00 twin in twin", 2),
    ] {
        assert_eq!(options(text).len(), len, "{text}");
    }
    let word = &options("8 dax")[0];
    assert_eq!(word.selected, heavy);
    assert_eq!(word.options, [heavy.clone(), wet.clone()]);
    for (text, start, end, expected) in [
        ("8 dax", 2, 5, "8 wet daxes"),
        ("8 dax + 3 dax", 10, 13, "8 wet daxes + 3 wet daxes"),
        ("8 dax in glims", 2, 5, "IncompatibleUnits: 8 dax in glims"),
        ("8 blips", 2, 7, "8 blips"),
        ("8 dax", 1, 4, "8 heavy daxes"),
        ("8", 20, 30, "8"),
    ] {
        let mut q = query(text);
        q.choices.push(ReadingChoice {
            span: Span { start, end },
            reading: wet.clone(),
        });
        assert_eq!(read(&p, &q), expected);
    }
    let mut q = query("8 dax * 3 dax");
    q.choices.push(ReadingChoice {
        span: word.span,
        reading: wet.clone(),
    });
    let words = p.parse(&q).unwrap().ambiguous_words;
    assert_eq!(words[0].selected, wet);
    assert_eq!(words[1].selected, heavy);
    assert_eq!(words[0].options, word.options);
    for (text, a, b, expected) in [
        ("8 dax", 0., 3., "8 wet daxes"),
        ("8 dax", 3., 6., "8 wet daxes"),
        ("8 dax", 6., 3., "8 heavy daxes"),
        ("8 dax in glims", 0., 3., "8 heavy daxes → glims"),
        ("8 dax in dollops", 3., 0., "8 wet daxes → dollops"),
        ("8 dax / 2 dollops", 3., 0., "8 heavy daxes ÷ 2 dollops"),
    ] {
        let mut q = query(text);
        q.preferred = [(heavy.clone(), a), (wet.clone(), b)].into();
        assert_eq!(read(&p, &q), expected);
    }
    let mut q = query("8 lap");
    assert_eq!(read(&p, &q), "8 zorks");
    q.locale.region = "WW".into();
    assert_eq!(read(&p, &q), "8 zorklets");
    let mut q = query("9:00 twin in twin");
    let up = Reading::Zone("Twin, Up".into());
    let down = Reading::Zone("Twin, Down".into());
    q.choices.push(ReadingChoice {
        span: Span { start: 13, end: 17 },
        reading: down.clone(),
    });
    let parsed = p.parse(&q).unwrap();
    assert_eq!(parsed.ambiguous_words[0].selected, up);
    assert_eq!(parsed.ambiguous_words[1].selected, down);
    let line = p.print(&parsed.tree, &q.locale, &World);
    let source = Span { start: 5, end: 9 };
    assert_eq!(
        line.segment_of(source).unwrap().printed.text(&line.text),
        Some("Twin, Up")
    );
    q.choices.clear();
    q.preferred = [(down.clone(), 6.), (up.clone(), 3.)].into();
    for word in p.parse(&q).unwrap().ambiguous_words {
        assert_eq!(word.selected, down);
        assert_eq!(word.options, [down.clone(), up.clone()]);
    }
}
#[test]
fn competing_languages() {
    let mut d = data();
    let example = d.languages.remove(0);
    for (code, operator, n) in [("north", "per", 1000), ("south", "by", 1_000_000)] {
        let mut w = example.clone();
        w.code = code.into();
        w.roles.push(RoleWord {
            phrase: "pa".into(),
            role: operator.into(),
            ..Default::default()
        });
        if code == "south" {
            w.roles.push(RoleWord {
                phrase: "vu".into(),
                role: "at".into(),
                ..Default::default()
            })
        }
        for text in ["lim", "mul"] {
            w.number_words.push(NumberWord {
                text: text.into(),
                value: integer(n),
                kind: NumberWordKind::Scale,
            })
        }
        d.languages.push(w)
    }
    for (code, text, id) in [
        ("north", "gad", "zork"),
        ("south", "gad", "zorklet"),
        ("north", "vu", "zork"),
        ("north", "lim", "zork"),
        ("south", "lim", "zork"),
        ("north", "tik", "zorkling"),
        ("south", "tik", "zorkling"),
        ("north", "nord", "zorkling"),
        ("south", "sud", "zorkling"),
        ("north", "grik", "zorklet"),
        ("north", "grik", "whirl"),
    ] {
        d.spellings.push(UnitSpelling {
            language: Some(code.into()),
            ..spelling(text, id)
        });
    }
    let north = Parser::new(d.clone(), unitcast_rules::rules()).unwrap();
    d.languages.reverse();
    let south = Parser::new(d, unitcast_rules::rules()).unwrap();
    for (text, a, b) in [
        ("5 gad", "5 zorks", "5 zorklets"),
        ("5 mul glims", "5000 glims", "5,000,000 glims"),
        ("1 vu 2 zorklets", "1 zork + 2 zorklets", "1 × 2 zorklets"),
        ("1vu2zorklets", "1 zork + 2 zorklets", "1 × 2 zorklets"),
        (
            "60 pa 2 zorklets",
            "60 ÷ 2 zorklets",
            "60 zorklets × 2 zorklets",
        ),
        (
            "5 gad 3 tik",
            "5 zorks + 3 zorklings",
            "5 zorklets + 3 zorklings",
        ),
    ] {
        let mut q = query(text);
        assert_eq!(read(&north, &q), a);
        assert_eq!(read(&south, &q), b);
        let word = &north.parse(&q).unwrap().ambiguous_words[0];
        q.choices.push(ReadingChoice {
            span: word.span,
            reading: word.options.last().unwrap().clone(),
        });
        assert_eq!(read(&north, &q), b);
    }
    for (text, expected) in [
        ("grik in lim", "1 zorklet → zorks"),
        ("5 gad 3 nord", "5 zorks + 3 zorklings"),
        ("5 gad 3 sud", "5 zorklets + 3 zorklings"),
        ("5 mul nord", "5000 zorklings"),
        ("5 mul sud", "5,000,000 zorklings"),
        ("5 mul gad 3 sud", "5,000,000 zorklets + 3 zorklings"),
        ("5 zorks vu 2 sud", "5 zorks ÷ 2 zorklings"),
        ("60 glims pa 2 sud", "60 glims ÷ 2 zorklings"),
    ] {
        assert_eq!(read(&north, &query(text)), expected);
        assert_eq!(read(&south, &query(text)), expected);
    }
    for (text, expected) in [
        ("5 glims per lim bloops", "5 glims ÷ 1000 bloops"),
        ("5 glims / lim bloops", "5 glims ÷ 1000 bloops"),
        ("5 glims per lim", "5 glims/zork"),
    ] {
        assert_eq!(read(&north, &query(text)), expected);
    }
    let large = south.parse(&query("5 mul glims")).unwrap().ambiguous_words[0]
        .selected
        .clone();
    let unit = |id: &str| Reading::Unit(UnitReading::single(id));
    for (a, b, c, expected) in [
        (0., 2.9, 0., false),
        (0., 3.1, 0., true),
        (1., 4.9, 0., false),
        (1., 5.1, 0., true),
        (0., 0., 1.4, false),
        (0., 0., 1.6, true),
        (1., 0., 2.4, false),
        (1., 0., 2.6, true),
    ] {
        let mut q = query("5 gad");
        q.preferred = [(unit("zork"), a), (unit("zorklet"), b), (large.clone(), b)].into();
        q.languages.insert("south".into(), c);
        assert_eq!(
            read(&north, &q),
            if expected { "5 zorklets" } else { "5 zorks" }
        );
        if a == 0. {
            q.text = "5 mul glims".into();
            assert_eq!(
                read(&north, &q),
                if expected {
                    "5,000,000 glims"
                } else {
                    "5000 glims"
                }
            );
        }
    }
    let mut q = query("5 lim glims");
    let word = &north.parse(&q).unwrap().ambiguous_words[0];
    for uses in [0., 2., 20.] {
        q.preferred = [
            (unit("zork"), uses),
            (word.options.last().unwrap().clone(), 3.1),
        ]
        .into();
        assert_eq!(read(&north, &q), "5,000,000 glims");
        q.preferred = [(unit("zork"), uses), (word.selected.clone(), 3.1)].into();
        assert_eq!(read(&south, &q), "5000 glims");
    }
    let mut q = query("5 mul gad");
    let words = north.parse(&q).unwrap().ambiguous_words;
    assert_eq!(words.len(), 2);
    q.choices = words
        .iter()
        .map(|word| ReadingChoice {
            span: word.span,
            reading: word.options.last().unwrap().clone(),
        })
        .collect();
    assert_eq!(read(&north, &q), "5,000,000 zorklets");
    let picked = north.parse(&q).unwrap();
    for ((word, choice), old) in picked.ambiguous_words.iter().zip(q.choices).zip(words) {
        assert_eq!(word.selected, choice.reading);
        assert!(old.options.iter().all(|r| word.options.contains(r)));
    }
    for text in ["5 tik", "5 glims in glims", "5 vu", "5 nord"] {
        assert!(
            north
                .parse(&query(text))
                .unwrap()
                .ambiguous_words
                .is_empty()
        );
    }
    for (text, lang) in [
        ("5 nord", "north"),
        ("5 tik", ""),
        ("5 gad", ""),
        ("5 gad 3 sud", "south"),
    ] {
        assert_eq!(
            north
                .parse(&query(text))
                .unwrap()
                .languages
                .into_iter()
                .collect::<Vec<_>>()
                .join(","),
            lang
        );
    }
    let mut q = query("5 gad");
    for (id, lang) in [("zork", "north"), ("zorklet", "south")] {
        q.choices = vec![ReadingChoice {
            span: Span { start: 2, end: 5 },
            reading: unit(id),
        }];
        assert_eq!(north.parse(&q).unwrap().languages, [lang.to_owned()].into());
    }
    q.choices.clear();
    q.seen.push(ReadingChoice {
        span: Span { start: 2, end: 5 },
        reading: unit("zork"),
    });
    q.text = "5 gad 3 sud".into();
    assert_eq!(read(&south, &q), "5 zorks + 3 zorklings");
}
#[test]
fn shifted_ranges() {
    let p = parser();
    let hours = [
        "0:00", "1", "unu", "3:30", "9.30", "09:00", "12", "12:30", "17:00", "17",
    ];
    for (before, after) in [("sunhoro ", ""), ("sunzorko ", ""), ("", " zorkosune")] {
        for a in hours {
            for b in hours {
                let x = format!("{before}{a}{after}");
                let y = format!("{before}{b}{after}");
                for (start, end) in [(x.as_str(), y.as_str()), (&x, b), (a, &y)] {
                    for rest in ["", " late", " today", " middle"] {
                        for text in [
                            format!("from {start}{rest} to {end}{rest}"),
                            format!("from {start} to {end}{rest}"),
                            format!("zorkages from {start} to {end}{rest}"),
                            format!("between {start}{rest} and {end}"),
                            format!("{start}{rest} - {end}{rest}"),
                            format!("{start}{rest} - {end}"),
                            format!("{start}-{end}{rest}"),
                        ] {
                            let q = query(&text);
                            if let Ok(parsed) = p.parse(&q) {
                                let line = p.print(&parsed.tree, &q.locale, &World).text;
                                let amount = |s: &str| {
                                    s.split_once(' ').is_some_and(|(n, u)| {
                                        n.parse::<f64>().is_ok() && matches!(u, "zorks" | "zork")
                                    })
                                };
                                assert!(
                                    text.matches("zorkosune").count() == 2
                                        && line
                                            .split_once(" − ")
                                            .is_some_and(|(l, r)| amount(l) && amount(r)),
                                    "{text}: {line}"
                                );
                            }
                        }
                    }
                }
            }
        }
    }
}

mod random;

#[test]
fn round_trip() {
    let p = parser();
    let mut generator = random::Queries::default();
    let mut accepted = 0;
    for _ in 0..4000 {
        let text = generator.next();
        let mut q = query(&text);
        let Ok(parsed) = p.parse(&q) else { continue };
        for format in 0..3 {
            if format == 1 {
                q.locale.decimal_separator = ',';
                q.locale.group_separator = Some('.');
                q.locale.date_order = DateOrder::DayFirst;
            }
            if format == 2 {
                q = query(&text);
                q.locale.hour24 = true;
            }
            let line = p.print(&parsed.tree, &q.locale, &World);
            let mut last = 0;
            for segment in &line.segments {
                assert!(
                    segment.source.start < segment.source.end
                        && segment.source.end <= text.encode_utf16().count(),
                    "{text} {line:?}"
                );
                assert!(
                    last <= segment.printed.start
                        && segment.printed.end <= line.text.encode_utf16().count()
                );
                last = segment.printed.end;
            }
            // An operator can itself be a phrase. Outside the operator
            // no connector from the input should survive in the formula.
            for word in line
                .text
                .split(World.temporal().at_zone)
                .flat_map(|part| part.split(|ch: char| !ch.is_alphabetic()))
            {
                assert!(
                    !"per at for in to into of off on by than after before from ago and a each"
                        .split_whitespace()
                        .any(|w| w == word)
                );
            }
            q.text = line.text.clone();
            let again = p
                .parse(&q)
                .unwrap_or_else(|e| panic!("{text} wrote {} {e:?}", line.text));
            assert!(
                parsed.tree.same_meaning(&again.tree),
                "{text} wrote {}",
                line.text
            );
            assert_eq!(p.print(&again.tree, &q.locale, &World).text, line.text);
        }
        accepted += 1;
        if accepted == 2000 {
            break;
        }
    }
    assert_eq!(accepted, 2000);
}

#[test]
fn today() {
    check(include_str!("cases/today.txt"));
}

#[test]
fn zone_difference() {
    check(include_str!("cases/zonedifference.txt"));
}

#[test]
fn generated_grammar_is_current() {
    let mut rules = unitcast_rules::rules();
    let reference = include_str!("../../../docs/GRAMMAR.md");
    assert_eq!(grammar(&rules).unwrap(), reference);
    rules.reverse();
    assert_eq!(grammar(&rules).unwrap(), reference);
}

#[test]
fn conflicting_reductions_have_a_witness() {
    const AMBIGUOUS: &Relation = &Relation {
        level: SUM,
        association: Association::Left,
        reductions: &[
            Reduction {
                condition: "plain",
                predicate: "f.left_plain",
                accepts: |f| f.left_plain,
                action: Action::Add,
            },
            Reduction {
                condition: "same",
                predicate: "f.same",
                accepts: |f| f.same,
                action: Action::Multiply,
            },
        ],
    };
    let witness = Facts {
        left_plain: true,
        same: true,
        ..Facts::default()
    };
    assert_eq!(AMBIGUOUS.decide(&witness), Err(Conflict("plain", "same")));
    let slot = Production::Infix(AMBIGUOUS);
    let duplicate = Rule::new("competing", &[])
        .bind("join", slot)
        .bind("join", slot);
    assert_eq!(
        grammar(&[duplicate]),
        Err(ConfigError::InvalidRelation("join".into()))
    );
}
