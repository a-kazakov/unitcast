//! The same score must select a unit, a place, a word or an implicit angle.
use super::fixture;
use crate::{Engine, Pick, Scores};
use std::collections::{BTreeMap, BTreeSet};
use unicode_normalization::{UnicodeNormalization, char::is_combining_mark};
use unitcast_number::One;
use unitcast_parser::{Expr, Query, Reading, UnitReading, UnitSpelling};

fn uses_to_win(mut wins: impl FnMut(f64) -> bool) -> f64 {
    if wins(0.) {
        return 0.;
    }
    let (mut low, mut high) = (0., 100.);
    while high - low > 0.0001 {
        let middle = (low + high) / 2.;
        if wins(middle) {
            high = middle;
        } else {
            low = middle;
        }
    }
    high
}

#[test]
fn second_meanings_share_a_threshold() {
    let (english, mut r) = fixture();
    r.count = 1;
    let spanish = Engine::new(vec!["es".into(), "de".into()], "en").unwrap();
    let bilingual = Engine::new(vec!["en".into(), "es".into()], "en").unwrap();
    for (e, text, name, threshold) in [
        (&english, "20 nm", None, 1.5),
        (&english, "$100", None, 1.5),
        (&english, "9 am Portland", None, 1.5),
        (&english, "sin 30", None, 1.5),
        (&english, "5 years", None, 1.5),
        (&spanish, "5 ct", Some("euro cents"), 3.),
        (&bilingual, "5 mil USD", None, 3.),
    ] {
        let initial = e.answer(text, &r);
        assert_eq!(initial.menus.len(), 1, "{text}");
        let word = &initial.menus[0];
        let option = word
            .options
            .iter()
            .find(|o| o.reading != word.selected && name.is_none_or(|n| n == o.name))
            .unwrap();
        let mut choice = r.clone();
        choice.picks = vec![Pick {
            start: word.span.start,
            end: word.span.end,
            reading: option.reading.clone(),
            default: false,
        }];
        let picked = e.answer(text, &choice);
        let keys = picked
            .units
            .iter()
            .filter(|u| !initial.units.contains(u))
            .collect::<Vec<_>>();
        assert_eq!(keys.len(), 1, "{text} {:?}", picked.units);
        let target = picked.parsed.unwrap().text;
        choice.picks.clear();
        let uses = uses_to_win(|n| {
            choice.favourites =
                Scores::decode(&format!("{n}\t{}\t{}", r.now.as_millisecond(), keys[0]));
            e.answer(text, &choice).parsed.unwrap().text == target
        });
        assert!(
            (uses - threshold).abs() < 0.005,
            "{text} {target}: {uses} != {threshold}"
        );
    }
}

fn plain(text: &str) -> String {
    text.nfd()
        .filter(|&c| !is_combining_mark(c))
        .collect::<String>()
        .to_lowercase()
}

// Score candidates directly from the data. No parser comparison or weight
// helper is used by this calculation.
fn scores(text: &str, spellings: &[&UnitSpelling]) -> BTreeMap<Reading, (f64, f64)> {
    let mut matches = spellings
        .iter()
        .copied()
        .filter(|s| {
            s.text == text
                || !s.case_sensitive
                || s.text.encode_utf16().count() == 1
                || !s.text.contains(' ') && s.text.chars().filter(|c| c.is_alphabetic()).count() > 1
        })
        .collect::<Vec<_>>();
    matches.sort_by_key(|s| {
        let generated = s.abbreviated && s.exact_alternative;
        (generated, s.text != text, s.unlikely)
    });
    let mut out = BTreeMap::new();
    for s in matches {
        let place = out.len();
        let hints = if s.text == text { 1. } else { 0.5 } * if s.unlikely { 0.25 } else { 1. };
        // A rare printed symbol can have the same reading as an
        // established spelling in a different case. Both compete.
        let (_, best) = out
            .entry(Reading::Unit(s.reading.clone()))
            .or_insert((3. / (1. + place as f64), 0_f64));
        *best = best.max(hints);
    }
    out
}

#[test]
fn thresholds_of_all_ambiguous_spellings() {
    let (e, r) = fixture();
    let mut q = e.settings("", &r).0;
    let mut spellings = BTreeMap::<_, Vec<_>>::new();
    let mut names = BTreeSet::new();
    for s in &e.parser.data.spellings {
        spellings.entry(plain(&s.text)).or_default().push(s);
        names.insert(s.text.as_str());
    }
    let mut tested = 0;
    let mut errors = vec![];
    for text in names {
        q.text = format!("5 {text}");
        q.preferred.clear();
        let Ok(parsed) = e.parser.parse(&q) else {
            continue;
        };
        let [word] = parsed.ambiguous_words.as_slice() else {
            continue;
        };
        if word.span.start != 2 || word.span.end != q.text.encode_utf16().count() {
            continue;
        }
        tested += 1;
        let table = scores(text, &spellings[&plain(text)]);
        let best = word
            .options
            .iter()
            .filter_map(|reading| table.get(reading))
            .map(|(start, hints)| start * hints)
            .fold(0., f64::max);
        for reading in &word.options {
            if let Reading::Word(_) = reading {
                // The score table describes units. Check other readings
                // against their own vocabulary and select each one.
                let data = &e.parser.data;
                let language = &data.languages[0];
                let key = plain(text);
                let suffix = language
                    .number_suffixes
                    .iter()
                    .any(|n| plain(&n.text) == key);
                let scale = language.number_words.iter().any(|n| {
                    n.kind == unitcast_parser::NumberWordKind::Scale && plain(&n.text) == key
                });
                let constant = data.constants.iter().any(|c| plain(&c.phrase) == key);
                let phrase = text.split_once(' ').is_some_and(|(first, _)| {
                    spellings[&key].iter().any(|s| s.qualified && s.abbreviated)
                        && language
                            .roles
                            .iter()
                            .any(|r| plain(&r.phrase) == plain(first))
                });
                assert!(suffix || scale || constant || phrase, "{text}: {reading:?}");
                q.choices = vec![unitcast_parser::ReadingChoice {
                    reading: reading.clone(),
                    span: word.span,
                }];
                assert_eq!(
                    e.parser.parse(&q).unwrap().ambiguous_words[0].selected,
                    *reading
                );
                q.choices.clear();
                continue;
            }
            let Some((start, hints)) = table.get(reading) else {
                errors.push(format!("{text}: unexpected {reading:?}"));
                continue;
            };
            let expected = (best / hints - start).max(0.);
            // A reading that wins with more uses than that and not with fewer has exactly this threshold.
            let mut wins = |n: f64| {
                q.preferred = BTreeMap::from([(reading.clone(), n)]);
                let parsed = e.parser.parse(&q).unwrap();
                assert_eq!(parsed.ambiguous_words.len(), 1, "{text} {n}");
                let current = &parsed.ambiguous_words[0];
                if matches!(word.selected, Reading::Word(_)) {
                    // Measure the order among units even when a scale ranks first.
                    let mut units = current.options.iter();
                    units.find(|r| matches!(r, Reading::Unit(_))) == Some(reading)
                } else {
                    current.selected == *reading
                }
            };
            if !wins(expected + 0.001) || expected > 0. && wins((expected - 0.001).max(0.)) {
                errors.push(format!("{text}: {reading:?} does not win at {expected:.5}"));
            }
        }
    }
    assert!(tested > 100, "{tested}");
    assert!(
        errors.is_empty(),
        "{} wrong thresholds of {tested} spellings\n{}",
        errors.len(),
        errors.into_iter().take(50).collect::<Vec<_>>().join("\n")
    );
}

#[test]
fn a_simple_result_is_a_hint() {
    let (e, r) = fixture();
    for (text, expected) in [
        ("8 oz / 2 cups", "8 US fluid ounces ÷ 2 US cups"),
        ("1 cup / 8 oz", "1 US cup ÷ 8 US fluid ounces"),
        ("10 lb / 8 oz", "10 pounds ÷ 8 ounces"),
        ("6 m / 2 s", "6 meters ÷ 2 seconds"),
        ("60 miles / 30 m", "60 miles ÷ 30 meters"),
        ("100 km / 50 m", "100 kilometers ÷ 50 meters"),
        ("10 m * 5 ft", "10 meters × 5 feet"),
        ("$100 / 5 pounds", "100 USD ÷ 5 pounds"),
        ("5 pounds / 2 usd", "5 pounds ÷ 2 USD"),
    ] {
        let q = e.settings(text, &r).0;
        let tree = e.parser.parse(&q).unwrap().tree;
        assert_eq!(
            e.parser.print(&tree, &r.locale, &*e.shown).text,
            expected,
            "{text}"
        );
    }
}

fn selected(e: &Engine, q: &Query) -> Option<Reading> {
    let parsed = e.parser.parse(q).ok()?;
    if let [word] = parsed.ambiguous_words.as_slice() {
        return Some(word.selected.clone());
    }
    let Some(Expr::Quantity(_, unit)) = parsed.tree.calculation() else {
        return None;
    };
    let [u] = unit.as_slice() else { return None };
    Some(Reading::Unit(UnitReading::single(&u.id)))
}

#[test]
fn local_names_prefer_money_only_among_currencies() {
    let (e, r) = fixture();
    let money = |u: &UnitReading| {
        u.count.is_one()
            && matches!(u.factors.as_slice(),[(id,_)] if e.catalog.unit(id).is_some_and(|u|u.scale.currency.is_some()))
    };
    let mut count = 0;
    let mut q = e.settings("", &r).0;
    let mut errors = vec![];
    for s in &e.parser.data.spellings {
        if s.unlikely || !money(&s.reading) {
            continue;
        }
        count += 1;
        q.text = if s.written_after {
            format!("5 {}", s.text)
        } else {
            format!("{} 5", s.text)
        };
        q.local.clear();
        if matches!(selected(&e,&q),Some(Reading::Unit(u)) if money(&u)) {
            let expected = Reading::Unit(s.reading.clone());
            q.local.insert(expected.clone());
            let actual = selected(&e, &q);
            if actual.as_ref() != Some(&expected) {
                errors.push(format!("{}: {actual:?}, expected {expected:?}", q.text));
            }
        }
    }
    assert!(count > 300, "{count}");
    assert!(errors.is_empty(), "{}", errors.join("\n"));
    for (text, currency) in [
        ("5 pounds", "GBP"),
        ("10 L", "HNL"),
        ("5 cup", "CUP"),
        ("3 ps", "GBP"),
    ] {
        q.text = text.into();
        q.local.clear();
        let ordinary = e.parser.parse(&q).unwrap();
        q.local.insert(Reading::Unit(UnitReading::single(currency)));
        let local = e.parser.parse(&q).unwrap();
        assert_eq!(
            e.parser.print(&ordinary.tree, &r.locale, &*e.shown).text,
            e.parser.print(&local.tree, &r.locale, &*e.shown).text,
            "{text}"
        );
    }
}
