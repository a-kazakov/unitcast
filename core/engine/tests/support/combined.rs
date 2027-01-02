use super::*;
use unitcast::{Engine, Scores};
use unitcast_catalog::UnitSet;
use unitcast_number::{Signed, finite_decimal};
use unitcast_parser::{PrintedWords, UnitPlace};

fn answers(e: &Engine, query: &str, uses: &BTreeMap<String, usize>) -> Vec<Answer> {
    let mut r = request("en");
    r.count = 24;
    let rows = uses
        .iter()
        .map(|(key, n)| format!("{n}.0\t{}\t{key}", r.now.as_millisecond()))
        .collect::<Vec<_>>();
    r.favourites = Scores::decode(&rows.join("\n"));
    let result = e.answer(query, &r);
    assert!(result.error.is_none(), "{query}: {:?}", result.error);
    result.answers
}

fn belongs(a: &Answer, set: &UnitSet) -> bool {
    a.kind == Kind::Combined && a.units.last() == Some(&set.key)
}

#[test]
fn each_set_can_be_listed_requested_retyped_and_preferred() {
    let c = Catalog::load().unwrap();
    let r = request("en");
    let w = World::new(&c, &r);
    let e = engine(&["en"], "en");
    let name = |id: &str| w.words.name_of(id, UnitPlace::Alone);
    let factor = |id: &str| c.unit(id).unwrap().scale.factor.clone();
    let number = |text: &str| match w.read(text) {
        Value::Quantity(n, _) => n.real().unwrap().clone(),
        _ => panic!("no amount in {text}"),
    };
    let mut checked = 0;
    let mut rivals = 0;
    // A decimal set only has a different decimal point from the amount in its first unit, and goes last.
    let (decimal_sets, sets): (Vec<_>, Vec<_>) = c.sets.iter().partition(|set| {
        let ratio = factor(&set.units[0]) / factor(&set.units[1]);
        ratio.to_string().trim_end_matches('0') == "1"
    });
    for (set, query) in decimal_sets.iter().zip(["5 ft 9 in", "5 lb 3 oz"]) {
        let rows = answers(&e, query, &BTreeMap::new());
        let place = rows.iter().position(|a| belongs(a, set));
        assert!(place.unwrap() > 3, "{query}: {place:?}");
    }
    assert_eq!(decimal_sets.len(), 2);
    for set in sets {
        let dimension = &c.unit(&set.units[0]).unwrap().dimension;
        let base = c.base_units(dimension).unwrap_or_default();
        let base = if let [(unit, _)] = base.as_slice() {
            unit
        } else {
            set.units.last().unwrap()
        };
        let mut queries = vec![];
        let smallest = set.units.last().unwrap();
        let target = set
            .units
            .iter()
            .map(|u| name(u))
            .collect::<Vec<_>>()
            .join(" + ");
        for (i, u) in set.units.iter().enumerate() {
            assert!(
                !answers(&e, &format!("2 {}", name(u)), &BTreeMap::new())
                    .iter()
                    .any(|a| belongs(a, set))
            );
            if u == smallest {
                continue;
            }
            for literal in ["1.37", "2.718281828", "5.9", "11.6054"] {
                let amount = decimal(literal).unwrap() * factor(u);
                if i > 0 && amount >= factor(&set.units[i - 1]) {
                    continue;
                }
                let scale = integer(10).pow(12);
                let rounded = (amount / factor(base) * &scale).round() / scale;
                let query = format!("{} {}", finite_decimal(&rounded).unwrap(), name(base));
                let rows = answers(&e, &query, &BTreeMap::new());
                let matched = rows.iter().filter(|a| belongs(a, set)).collect::<Vec<_>>();
                assert_eq!(matched.len(), 1, "{query} {}", set.key);
                let text = &matched[0].text;
                assert!(
                    (number(text) - number(&query)).abs() <= factor(smallest) / integer(100),
                    "{query} {text}"
                );
                assert!(
                    !answers(&e, text, &BTreeMap::new())
                        .iter()
                        .any(|a| belongs(a, set)),
                    "{text}"
                );
                let asked = answers(&e, &format!("{query} in {target}"), &BTreeMap::new());
                assert_eq!(
                    asked.iter().map(|a| &a.text).collect::<Vec<_>>(),
                    [text],
                    "{query} in {target}"
                );
                checked += 1;
                queries.push(query);
            }
        }
        let q = &queries[0];
        let used = e.answer(&format!("{q} in {target}"), &r).units;
        let uses = |n| {
            used.iter()
                .map(|u| (u.clone(), n))
                .collect::<BTreeMap<_, _>>()
        };
        let rank = |prefs| {
            answers(&e, q, &prefs)
                .iter()
                .position(|a| belongs(a, set))
                .unwrap()
        };
        assert!(rank(uses(1)) <= rank(uses(0)));
        let mut prefs = uses(5);
        assert_eq!(rank(prefs.clone()), 0, "{q}");
        prefs.extend(set.units.iter().map(|u| (u.clone(), 6)));
        assert_eq!(rank(prefs.clone()), 0, "{q}");
        prefs.insert(set.units[0].clone(), 11);
        assert_eq!(rank(prefs), 1, "{q}");
        if c.sets.iter().any(|other| {
            other.key != set.key && &c.unit(&other.units[0]).unwrap().dimension == dimension
        }) {
            rivals += 1;
            let fav = set
                .units
                .iter()
                .chain([&set.key])
                .map(|u| (u.clone(), 3))
                .collect();
            let rows = answers(&e, queries.last().unwrap(), &fav);
            assert!(belongs(
                rows.iter().find(|a| a.kind == Kind::Combined).unwrap(),
                set
            ));
        }
    }
    assert!(rivals > 0 && checked >= 4 * (c.sets.len() - decimal_sets.len()));
}

#[test]
fn order_up_to_the_first_combined_answer() {
    let e = engine(&["en"], "en");
    for (text, expected) in [
        ("176 cm", "5.77 ft · 5 ft 9.29 in"),
        ("75 kg", "165.35 lb · 165 lb 5.55 oz"),
        ("5.5 ft", "1.6764 m · 5 ft 6 in"),
        ("100 oz", "2.83 kg · 6.25 lb · 6 lb 4 oz"),
        ("90 min", "1.5 h · 1 h 30 min"),
        (
            "100000 s",
            "1.16 days · 27.78 h · 1,666.67 min · 1 day 3 h 46 min 40 s",
        ),
    ] {
        let rows = answers(&e, text, &BTreeMap::new());
        let count = rows.iter().position(|a| a.kind == Kind::Combined).unwrap() + 1;
        assert_eq!(
            rows.iter()
                .take(count)
                .map(|a| a.text.as_str())
                .collect::<Vec<_>>()
                .join(" · "),
            expected,
            "{text}"
        );
    }
}
