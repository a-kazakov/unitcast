use super::*;
use unitcast_catalog::{Unit, key};
use unitcast_number::{Signed, Zero};
use unitcast_parser::{PrintedWords, UnitPlace};

#[test]
fn substitutions_preserve_the_value_dimension_and_target() {
    let catalog = Catalog::load().unwrap();
    let r = request("en");
    let world = World::new(&catalog, &r);
    let meaning = |text: &str| {
        let tree = world.parse(text)?;
        let Evaluation::Amount(a) = world.eval.evaluate(&tree.value).ok()? else {
            return None;
        };
        let target = match tree.target {
            Some(Target::Unit(u)) => Some(key(&factors(&u))),
            _ => None,
        };
        Some((a.value, a.dimension, target))
    };
    let (units, phrases) = include_str!("../fixtures/substitutions.txt")
        .split_once("\n\n")
        .unwrap();
    let kinds = units
        .lines()
        .map(|s| s.split_once(" | ").unwrap())
        .collect::<Vec<_>>();
    let mut checked = BTreeSet::new();
    let mut wrong = vec![];
    for (i, &(first, other)) in kinds.iter().enumerate() {
        for (j, &(second, alternate)) in kinds.iter().enumerate() {
            if first == second {
                continue;
            }
            for (index, line) in phrases.lines().enumerate() {
                // Each pair of units meets, and every unit is in every phrase.
                if !meets::meets(3, [i, j, index]) {
                    continue;
                }
                let row = line
                    .replace("{A}", first)
                    .replace("{B}", second)
                    .replace("{a}", other)
                    .replace("{b}", alternate);
                if checked.contains(&row) {
                    continue;
                }
                let (phrase, formula) = row.split_once(" | ").unwrap();
                let actual = meaning(phrase);
                if actual.is_none() || actual != meaning(formula) {
                    wrong.push(format!("{row}: {actual:?} vs {:?}", meaning(formula)));
                }
                checked.insert(row);
            }
        }
    }
    assert!(checked.len() > 1000);
    assert!(
        wrong.is_empty(),
        "{} failures, first {:?} ",
        wrong.len(),
        wrong.iter().take(10).collect::<Vec<_>>()
    );
}

fn compatible(a: &Unit, b: &Unit) -> bool {
    a.dimension == b.dimension
        && a.scale.currency == b.scale.currency
        && a.traits.turning == b.traits.turning
}

#[test]
fn two_unit_targets_use_whole_larger_units_and_the_remainder() {
    let c = Catalog::load().unwrap();
    let e = engine(&["en"], "en");
    let mut r = request("en");
    r.count = 5;
    let w = World::new(&c, &r);
    let name = |u: &Unit| w.words.name_of(&u.id, UnitPlace::Alone);
    let all = c
        .units
        .iter()
        .filter(|u| u.id == u.usual_id())
        .collect::<Vec<_>>();
    let mut kinds: Vec<Vec<&Unit>> = vec![];
    for &u in all.iter().filter(|u| u.scale.shift.is_zero()) {
        if let Some(group) = kinds.iter_mut().find(|g| compatible(u, g[0])) {
            group.push(u)
        } else {
            kinds.push(vec![u])
        }
    }
    kinds.retain(|g| g.len() > 1);
    let mut stream = stream::Stream::new();
    let mut seen = BTreeSet::new();
    let mut pairs = vec![];
    for i in 0..10_000 {
        let g = &kinds[i % kinds.len()];
        let (a, b) = (stream.pick(g), stream.pick(g));
        let ratio = &a.scale.factor / &b.scale.factor;
        if ratio > integer(1) && ratio < decimal("1e12").unwrap() && seen.insert((&a.id, &b.id)) {
            pairs.push((a, b))
        }
    }
    assert!(kinds.len() >= 20 && pairs.len() > 500);
    let number = |s: &str| match w.read(s) {
        Value::Quantity(a, _) => a.real().cloned(),
        _ => None,
    };
    let clashes = ["R", "sb", "pm", "MN", "mN", "م.ب", "Gs", "TK", "Grad"];
    let mut failures = vec![];
    let versions = w.words.spellings(&c).unwrap();
    // A plain name can select several standards of the same measure.
    let readings = |unit: &Unit| {
        let written = name(unit);
        let ids = versions
            .iter()
            .filter(|s| s.text == written)
            .filter_map(|s| match s.reading.factors.as_slice() {
                [(id, 1)] if compatible(unit, c.unit(id)?) => Some(id),
                _ => None,
            })
            .collect::<BTreeSet<_>>();
        c.variants(&unit.id).count().max(ids.len())
    };
    for (a, b) in pairs {
        let amount = format!("{}.37 {}", 1 + stream.next(9), name(a));
        let n = match (readings(a), readings(b)) {
            (1, n) | (n, 1) => n,
            _ => 5,
        };
        for (x, y) in [(a, b), (b, a)] {
            let q = format!("{amount} in {} + {}", name(x), name(y));
            let result = e.answer(&q, &r);
            assert_eq!(result.answers.len(), n, "{q}: {:?}", result.error);
            let ans = &result.answers[0];
            assert_eq!(ans.kind, Kind::Combined, "{q}");
            assert_eq!(ans.units[..2], [a.id.clone(), b.id.clone()], "{q}");
            let line = result.parsed.unwrap().text;
            assert_eq!(
                e.answer(&line, &r).answers.first().map(|a| &a.text),
                Some(&ans.text),
                "{q}: {line}"
            );
            if !ans.text.split(' ').any(|w| clashes.contains(&w)) {
                let actual = number(&ans.text);
                if actual.as_ref().is_none_or(|v| {
                    (v - number(&q).unwrap()).abs() > &b.scale.factor / integer(100)
                }) {
                    failures.push(format!(
                        "{q}: {} parses as {:?}",
                        ans.text,
                        w.parse(&ans.text)
                    ));
                }
            }
        }
    }
    for _ in 0..200 {
        let (a, b) = (stream.pick(&all), stream.pick(&all));
        if a.dimension == b.dimension || matches!(name(b).split(' ').next(), Some("degrees" | "US"))
        {
            continue;
        }
        let q = format!("5 {} in {} + {}", name(a), name(a), name(b));
        // The plain source may also name a measure of the second
        // dimension. Pin the intended reading for the incompatibility check.
        r.picks = vec![unitcast::Pick {
            start: 2,
            end: 2 + name(a).encode_utf16().count(),
            reading: format!("1*{}^1", a.id),
            default: false,
        }];
        assert_eq!(
            e.answer(&q, &r).error.map(|e| e.reason),
            Some(unitcast::Reason::IncompatibleUnits),
            "{q}"
        );
    }
    assert!(
        failures.is_empty(),
        "{} failures, first {:?}",
        failures.len(),
        failures.iter().take(4).collect::<Vec<_>>()
    );
}
