#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects)]

use std::collections::{BTreeMap, BTreeSet};
use unitcast_catalog::{Catalog, language_codes, language_files};
use unitcast_number::{Constant, Function, decimal, integer};
use unitcast_parser::{NumberWordKind, PrintedWords, UnitPlace, UnitSpelling};

fn unique<T: Ord>(items: impl IntoIterator<Item = T>) {
    let mut seen = BTreeSet::new();
    assert!(items.into_iter().all(|x| seen.insert(x)));
}

#[test]
fn vocabulary() {
    let catalog = Catalog::load().unwrap();
    let vocab = catalog.vocabulary().unwrap();
    for name in [
        "february",
        "feb",
        "tuesday",
        "tue",
        "Japan",
        "PST",
        "São Paulo",
    ] {
        assert!(vocab.names.contains(name));
    }
    for name in ["UTC", "GMT", "per", "one"] {
        assert!(!vocab.names.contains(name));
    }
    assert!(vocab.symbols.contains("m2") && vocab.symbols.contains("m3"));
}

#[test]
fn words_and_calendar() {
    let catalog = Catalog::load().unwrap();
    let data = catalog.parser_data(&["en".into()], "en").unwrap();
    let printed = catalog.language("en").unwrap();
    let words = &data.languages[0];
    assert_eq!(
        data.functions
            .iter()
            .map(|f| f.function)
            .collect::<BTreeSet<_>>(),
        Function::ALL.iter().copied().collect()
    );
    assert_eq!(
        data.constants
            .iter()
            .map(|f| f.constant)
            .collect::<BTreeSet<_>>(),
        Constant::ALL.iter().copied().collect()
    );
    unique(words.roles.iter().map(|r| (&r.role, &r.phrase)));
    unique(words.functions.iter().map(|r| (&r.phrase, r.after)));
    unique(words.operators.iter().map(|r| &r.phrase));
    unique(words.number_words.iter().map(|r| &r.text));
    unique(words.number_suffixes.iter().map(|r| &r.text));
    let by_kind = |kind| {
        words
            .number_words
            .iter()
            .filter(|n| n.kind == kind)
            .map(|n| n.value.clone())
            .collect::<Vec<_>>()
    };
    assert_eq!(
        by_kind(NumberWordKind::Unit),
        (0..20).map(integer).collect::<Vec<_>>()
    );
    assert_eq!(
        by_kind(NumberWordKind::Ten),
        (20..100).step_by(10).map(integer).collect::<Vec<_>>()
    );
    for (name, value) in [("thirteen", 13), ("forty", 40), ("million", 1_000_000)] {
        assert!(
            words
                .number_words
                .iter()
                .any(|word| word.text == name && word.value == integer(value))
        );
    }
    assert_eq!(
        words
            .number_suffixes
            .iter()
            .filter(|s| s.stands_alone)
            .map(|s| s.text.as_str())
            .collect::<Vec<_>>(),
        ["k"]
    );
    for (i, name) in
        "January February March April May June July August September October November December"
            .split(' ')
            .enumerate()
    {
        let n = i as i32 + 1;
        assert_eq!(words.calendar.months[&name.to_lowercase()], n);
        assert_eq!(words.calendar.months[&name[..3].to_lowercase()], n);
        assert_eq!(printed.date(2027, n, 5), format!("{name} 5, 2027"));
    }
    assert_eq!(words.calendar.months["sept"], 9);
    for (i, name) in "monday tuesday wednesday thursday friday saturday sunday"
        .split(' ')
        .enumerate()
    {
        assert_eq!(words.calendar.weekdays[name], i as i32 + 1);
        assert_eq!(words.calendar.weekdays[&name[..3]], i as i32 + 1);
    }
    assert_eq!(printed.time("8:30", true), "8:30 am");
    assert_eq!(printed.time("8:30", false), "8:30 pm");
    for phrase in [
        printed.percent(),
        printed.number_base(),
        printed.timestamp(),
    ] {
        assert!(words.roles.iter().any(|r| r.phrase == phrase));
    }
}

#[test]
fn language_schema() {
    let mut expected_keys = None;
    assert_eq!(language_codes().count(), 75);
    for code in language_codes() {
        let files = language_files(code).unwrap();
        let keys = |text: &'static str| {
            text.lines()
                .filter(|l| !l.starts_with('#'))
                .filter_map(|l| l.split_once(':').map(|(k, _)| k))
        };
        let mut required = keys(files.words)
            .filter(|key| {
                let head = key.split(' ').next().unwrap();
                !matches!(
                    head,
                    "number"
                        | "myriad"
                        | "letters"
                        | "place"
                        | "moment"
                        | "from-today"
                        | "half-past"
                        | "month"
                        | "weekday"
                        | "this-weekday"
                        | "decimals-after"
                        | "tenths-left"
                        | "in-unit"
                        | "how-many-unit"
                ) && !key.starts_with("oclock ")
                    && !key.starts_with("oclock-before ")
                    && *key != "part 1.5"
            })
            .collect::<BTreeSet<_>>();
        assert_eq!(
            required.remove("source-after"),
            required.remove("target-after"),
            "{code}: conversion particles come in pairs"
        );
        assert_eq!(
            &required,
            expected_keys.get_or_insert_with(|| required.clone()),
            "{code}"
        );
        let all = keys(files.calendar)
            .chain(keys(files.words))
            .collect::<BTreeSet<_>>();
        for (kind, range) in [
            ("month", 1..=12),
            ("weekday", 1..=7),
            ("from-today", -1..=1),
        ] {
            for i in range {
                assert!(
                    all.contains(format!("{kind} {i}").as_str()),
                    "{code} {kind} {i}"
                );
            }
        }
        for key in ["ahead", "passed"] {
            for unit in ["year", "day", "hour", "minute", "second"] {
                assert!(
                    all.contains(format!("{key} {unit}").as_str()),
                    "{code} {key} {unit}"
                );
            }
        }
        for key in ["date", "time", "locale"] {
            assert!(all.contains(key), "{code} {key}");
        }
    }
}

#[test]
fn unit_forms_and_lengths() {
    let c = Catalog::load().unwrap();
    let l = c.language("en").unwrap();
    let p = UnitPlace::After(None);
    unique(
        c.units
            .iter()
            .filter(|u| u.id == u.usual_id())
            .map(|u| (&u.dimension.0, l.symbol_of(&u.id, p))),
    );
    assert_eq!(l.symbol_of("kilometer", p), "km");
    assert_eq!(l.symbol_of("kilosmoot", p), "kilosmoots");
    for (n, name) in [("1", "mile"), ("1.5", "miles"), ("2", "miles")] {
        assert_eq!(
            l.name_of("mile", UnitPlace::After(Some(&decimal(n).unwrap()))),
            name
        );
    }
    assert_eq!(l.name_of("mile", UnitPlace::Each), "mile");
    assert_eq!(l.text_of("100 mile", UnitPlace::Each), "100 miles");
    for (id, name) in [
        ("mile/hour", Some("mph")),
        ("mile/gallon", Some("US mpg")),
        ("megabit/second", Some("Mbps")),
        ("kilometer/hour", None),
    ] {
        assert_eq!(l.shown_as(id), name);
    }
    let data = c.parser_data(&["en".into()], "en").unwrap();
    for (id, length) in [
        ("month", "30 days"),
        ("month-31", "31 days"),
        ("month-twelfth", "365/12 days"),
    ] {
        for text in ["month", length, &format!("months ({length})")] {
            assert!(
                data.spellings
                    .iter()
                    .any(|s| s.text == text && s.reading.factors == [(id.to_owned(), 1)]),
                "{text} {id}"
            );
        }
    }
    for spelling in &data.spellings {
        for (id, _) in &spelling.reading.factors {
            assert!(c.unit(id).is_some(), "{id}");
        }
    }
    for (code, id, expected) in [
        (
            "en",
            "month",
            ["30 days", "365.25/12 days", "365.2425/12 days"],
        ),
        ("es", "year", ["365 días", "365.25 días", "365.2425 días"]),
        ("pl", "year", ["365 dni", "365.25 dnia", "365.2425 dnia"]),
        (
            "pl",
            "month",
            ["30 dni", "365.25/12 dnia", "365.2425/12 dnia"],
        ),
    ] {
        let l = c.language(code).unwrap();
        assert_eq!(
            ["", "-julian", "-average"].map(|s| l.length_of(&format!("{id}{s}")).unwrap()),
            expected
        );
    }
}

#[test]
fn intentional_collisions() {
    let c = Catalog::load().unwrap();
    let data = c.parser_data(&["en".into()], "en").unwrap();
    let name = |s: &UnitSpelling| {
        let factors = s
            .reading
            .factors
            .iter()
            .map(|(id, n)| {
                let usual = c.unit(id).unwrap().usual_id();
                if *n == 1 {
                    usual.to_string()
                } else {
                    format!("{usual}^{n}")
                }
            })
            .collect::<Vec<_>>()
            .join("*");
        if s.reading.count == integer(1) {
            factors
        } else {
            format!("{} {factors}", s.reading.count)
        }
    };
    for (case, listed) in [
        (false, include_str!("../../data/test/collisions.txt")),
        (true, include_str!("../../data/test/case-collisions.txt")),
    ] {
        let mut groups = BTreeMap::<String, Vec<_>>::new();
        for s in &data.spellings {
            groups
                .entry(if case {
                    s.text.to_lowercase()
                } else {
                    s.text.clone()
                })
                .or_default()
                .push(s);
        }
        let mut actual = vec![];
        for (text, g) in groups {
            if case
                && (g.iter().all(|s| s.case_sensitive)
                    || g.iter().all(|s| s.text == g[0].text)
                    || g.iter().all(|s| s.reading == g[0].reading))
            {
                continue;
            }
            let mut seen = BTreeSet::new();
            let entries = g
                .iter()
                .map(|s| {
                    if case {
                        format!("{} = {}", s.text, name(s))
                    } else {
                        name(s)
                    }
                })
                .filter(|v| seen.insert(v.clone()))
                .collect::<Vec<_>>();
            if case {
                actual.push(entries.join(", "));
            } else if entries.len() > 1 {
                actual.push(format!("{text}: {}", entries.join(", ")));
            }
        }
        actual.sort();
        assert_eq!(
            actual,
            listed
                .lines()
                .filter(|l| !l.is_empty() && !l.starts_with('#'))
                .collect::<Vec<_>>()
        );
    }
}

#[test]
fn all_languages_build_a_complete_lexicon() {
    let catalog = Catalog::load().unwrap();
    for code in language_codes() {
        let locale = unitcast_catalog::locale_of(code).unwrap();
        assert!(!locale.region.is_empty());
        let data = catalog
            .parser_data(&[code.to_owned()], code)
            .unwrap_or_else(|err| panic!("{code}: {err:?}"));
        assert!(data.spellings.len() > catalog.units.len(), "{code}");
        assert!(data.spellings.iter().all(|s| !s.text.is_empty()), "{code}");
        for word in data
            .languages
            .iter()
            .flat_map(|l| &l.roles)
            .filter(|w| w.role == "how-many-unit")
        {
            let duration = &data.units[&data.clock].dimension;
            assert!(
                data.spellings.iter().any(|s| {
                    s.text == word.phrase
                        && catalog.dimension(&s.reading.factors).as_ref() == Some(duration)
                }),
                "{code}: {} must also name a duration",
                word.phrase
            );
        }
        for word in data.languages.iter().flat_map(|l| &l.number_words) {
            if !word.value.is_integer() {
                use unitcast_parser::NumberWordKind::{Fraction, Unit};
                assert!(matches!(word.kind, Unit | Fraction), "{code}: {word:?}");
            }
        }
    }
}

#[test]
fn percent_forms_allow_the_sign_next_to_either_word() {
    let data = Catalog::load()
        .unwrap()
        .parser_data(&["en".into()], "en")
        .unwrap();
    let roles = &data.languages[0].roles;
    for phrase in ["what % of", "what% of", "what %of", "how many % of"] {
        assert!(
            roles
                .iter()
                .any(|w| w.role == "share-of" && w.phrase == phrase),
            "{phrase}"
        );
    }
    assert!(!roles.iter().any(|w| w.phrase.contains("%age")));
}

#[test]
fn parts_share_every_local_spelling_including_joined_symbols() {
    let catalog = Catalog::load().unwrap();
    for code in language_codes() {
        let spellings = catalog.language(code).unwrap().spellings(&catalog).unwrap();
        for (source, part) in [("minute", "arcminute"), ("second", "arcsecond")] {
            let forms = |unit: &str, contextual: bool| {
                spellings
                    .iter()
                    .filter(|s| {
                        s.part == contextual
                            && matches!(s.reading.factors.as_slice(), [(id,1)] if id == unit)
                            && s.reading.count == integer(1)
                    })
                    .map(|s| s.text.as_str())
                    .collect::<BTreeSet<_>>()
            };
            let sources = forms(source, false);
            assert!(!sources.is_empty(), "{code} {source}");
            assert!(sources.is_subset(&forms(part, true)), "{code} {part}");
        }
    }
}
