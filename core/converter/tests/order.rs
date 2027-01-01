#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
#![allow(clippy::arithmetic_side_effects)]
use std::collections::BTreeMap;
use unitcast_catalog::*;
use unitcast_converter::*;
use unitcast_number::*;

fn rates() -> BTreeMap<String, Fraction> {
    [
        ("USD", "1"),
        ("EUR", "0.8"),
        ("JPY", "100"),
        ("GBP", "0.5"),
        ("CNY", "5"),
        ("CHF", "0.9"),
    ]
    .into_iter()
    .map(|(k, v)| (k.to_string(), decimal(v).unwrap()))
    .collect()
}
fn check(query: &str, written: bool, prefs: &Preferences, expected: &str) {
    let catalog = Catalog::load().unwrap();
    let families = Families::load(&catalog).unwrap();
    let (number, key) = query.split_once(' ').unwrap();
    let source = catalog.expression(key).unwrap();
    let rates = rates();
    let conversion = catalog.conversion(&rates);
    let value = decimal(number).unwrap() * conversion.factor_of(&source).unwrap()
        + conversion.zero_of(&source);
    let wanted = expected.split(", ").collect::<Vec<_>>();
    let rows = families.rank(
        &catalog,
        &rates,
        &Amount {
            value,
            dimension: catalog.dimension(&source).unwrap(),
            source: Some(source.clone()),
            written,
            inputs: vec![source],
            parts: vec![],
        },
        prefs,
        wanted.len(),
    );
    assert_eq!(
        rows.iter().map(|r| r.key.as_str()).collect::<Vec<_>>(),
        wanted,
        "{query}"
    );
}
#[test]
fn written_and_calculated_have_different_systems() {
    let p = Preferences::default();
    for (q, shown) in [
        ("5 kilometer", "mile, yard, meter"),
        ("5 mile", "kilometer, meter, yard"),
        ("100 celsius", "fahrenheit, kelvin"),
        ("80 EUR", "USD, JPY, GBP, CNY"),
        ("1 gram", "milligram"),
        ("2 nanosecond", "microsecond, millisecond, second"),
        ("2 second", "millisecond, minute, microsecond"),
        ("1e-30 meter", "nanometer"),
        ("5 person", "person"),
        ("30 mile/gallon", "liter-per-100-km, kilometer/liter"),
        ("1 rood", "meter^2, yard^2"),
        ("5 centigray", "milligray, rad"),
        ("60 revolution/minute", "hertz"),
        ("2 hertz", "revolution/minute"),
        ("0 kilometer", "mile, foot"),
        ("0 celsius", "fahrenheit, kelvin"),
    ] {
        check(q, true, &p, shown);
    }
    for (q, shown) in [
        ("8 kilometer", "kilometer, mile, meter"),
        ("100 USD", "USD, EUR, JPY, GBP, CNY"),
        ("1e40 meter", "light-year"),
        ("4 joule/kilogram", "joule/kilogram"),
        ("0.05 liter/kilometer", "liter-per-100-km, mile/gallon"),
    ] {
        check(q, false, &p, shown);
    }
}

#[test]
fn local_and_usage_hints_are_scoped_to_compatible_dimensions() {
    let mut prefs = Preferences::default();
    prefs.local.insert("CHF".into());
    check("80 EUR", true, &prefs, "CHF, USD, JPY, GBP, CNY");
    check("5 USD/kilogram", true, &prefs, "CHF/kilogram");
    prefs.uses.push(("GBP".into(), 10.));
    check("80 EUR", true, &prefs, "GBP, CHF, USD");
    for (uses, key) in [(3., "foot"), (20., "foot"), (40., "centimeter")] {
        prefs.uses = vec![("centimeter".into(), uses)];
        check("5 meter", true, &prefs, key);
    }
}

#[test]
fn each_family_member_can_win() {
    let c = Catalog::load().unwrap();
    let families = Families::load(&c).unwrap();
    let rates = c
        .currencies
        .iter()
        .map(|id| (id.clone(), integer(2)))
        .collect();
    let conversion = c.conversion(&rates);
    let mut pairs = 0;
    for unit in &c.units {
        let source = vec![(unit.id.to_owned(), 1)];
        let dim = &unit.dimension;
        for form in families.related(&c, &source) {
            if form.key == unit.usual_id() || form.dimension != *dim {
                continue;
            }
            let value = decimal("5.5").unwrap() * conversion.factor_of(&form.units[0]).unwrap()
                + conversion.zero_of(&form.units[0]);
            let prefs = Preferences {
                uses: vec![(form.key.clone(), 100.)],
                ..Default::default()
            };
            let amount = Amount {
                value,
                dimension: dim.clone(),
                source: Some(source.clone()),
                written: true,
                inputs: vec![source.clone()],
                parts: vec![],
            };
            let result = families.rank(&c, &rates, &amount, &prefs, 1);
            assert_eq!(result[0].key, form.key, "{} -> {}", unit.id, form.key);
            pairs += 1;
        }
    }
    assert!(pairs >= 500);
}

#[test]
fn starters_count_compound_parts_and_skip_sets() {
    let c = Catalog::load().unwrap();
    let f = Families::load(&c).unwrap();
    let best = |keys: &[&str]| {
        let p = Preferences {
            uses: keys.iter().map(|k| (k.to_string(), 10.)).collect(),
            ..Default::default()
        };
        f.starters(&c, "US", &p)
    };
    assert_eq!(best(&[])[0], "USD");
    assert_eq!(best(&["EUR/hour"])[..2], ["EUR", "hour"]);
    assert_eq!(best(&["kilometer/hour"])[0], "kilometer/hour");
    assert_eq!(best(&["foot+inch", "foot", "inch"])[..2], ["foot", "inch"]);
}

#[test]
fn split_carries_and_omits_empty_parts() {
    let c = Catalog::load().unwrap();
    let rates = rates();
    let conv = c.conversion(&rates);
    let units = ["inch", "foot"].map(|s| c.expression(s).unwrap());
    for (n, parts) in [
        ("11.9999999", vec![("foot", "1")]),
        ("0", vec![("inch", "0")]),
        ("63.5", vec![("foot", "5"), ("inch", "3.5")]),
    ] {
        let value = decimal(n).unwrap() * conv.factor_of(&units[0]).unwrap();
        let row = split(&conv, &value, &units).unwrap();
        assert_eq!(
            row.parts
                .iter()
                .map(|p| (key(&p.unit), p.value.clone()))
                .collect::<Vec<_>>(),
            parts
                .into_iter()
                .map(|(k, n)| (k.to_owned(), decimal(n).unwrap()))
                .collect::<Vec<_>>()
        );
    }
}
