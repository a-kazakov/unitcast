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
        ("CHF", "2"),
    ]
    .into_iter()
    .map(|(k, v)| (k.to_string(), decimal(v).unwrap()))
    .collect()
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
    let mut set = false;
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
            set |= form.units.len() > 1;
            pairs += 1;
        }
    }
    assert!(pairs >= 500 && set);
}

/// The few rows of a phone with the open keyboard have a usual unit of each system, however rare the written unit is.
#[test]
fn the_usual_units_are_always_in_the_first_rows() {
    let e = Examples::new();
    let prefs = Preferences::default();
    let rates = e
        .catalog
        .currencies
        .iter()
        .map(|id| (id.clone(), integer(2)))
        .collect();
    let conversion = e.catalog.conversion(&rates);
    let table = unitcast_catalog::families()
        .filter(|row| !row.starts_with('@'))
        .map(|row| {
            row.split('|')
                .skip(1)
                .map(|column| {
                    column
                        .split(',')
                        .map(|key| key.trim().trim_end_matches('!'))
                        .filter(|key| !key.is_empty())
                        .collect::<Vec<_>>()
                })
                .collect::<Vec<_>>()
        })
        .collect::<Vec<_>>();
    let (mut checked, mut missing) = (0, vec![]);
    for unit in &e.catalog.units {
        let source = vec![(unit.id.clone(), 1)];
        let related = e
            .families
            .related(&e.catalog, &source)
            .map(|form| form.key.as_str())
            .collect::<Vec<_>>();
        let Some(family) = table.iter().find(|row| row.concat() == related) else {
            assert!(related.is_empty());
            continue;
        };
        // A kind of thing without systems has its units in the last column.
        let (systems, others) = family.split_at(2);
        let columns = if systems.concat().is_empty() {
            others
        } else {
            systems
        };
        let columns = columns
            .iter()
            .filter(|column| !column.is_empty() && !column.contains(&unit.usual_id()))
            .collect::<Vec<_>>();
        for size in ["0.05", "5", "700"] {
            let amount = Amount {
                value: decimal(size).unwrap() * conversion.factor_of(&source).unwrap()
                    + conversion.zero_of(&source),
                dimension: unit.dimension.clone(),
                source: Some(source.clone()),
                written: true,
                inputs: vec![source.clone()],
                parts: vec![],
            };
            let rows = e.families.rank(&e.catalog, &rates, &amount, &prefs, 5);
            let shown = keys(&rows);
            for column in &columns {
                if !column.iter().any(|key| shown.contains(key)) {
                    missing.push(format!("{size} {}: {}", unit.id, shown.join(", ")));
                }
                checked += 1;
            }
        }
    }
    assert!(missing.is_empty(), "{}", missing.join("\n"));
    assert!(checked > 1000);
}

/// An amount of one thing for another one can be said both ways, and both are answers.
#[test]
fn a_quotient_and_its_inverse_are_answers_to_each_other() {
    let e = Examples::new();
    let forms = unitcast_catalog::families()
        .filter(|row| !row.starts_with('@'))
        .flat_map(|row| row.split(['|', ',']).skip(1))
        .map(|key| key.trim().trim_end_matches('!'))
        .filter_map(|key| e.catalog.expression(key))
        .collect::<Vec<_>>();
    for source in &forms {
        let inverse = e.catalog.dimension(source).unwrap().inverse();
        if source.len() > 1
            && inverse.0.len() > 1
            && forms
                .iter()
                .any(|f| e.catalog.dimension(f).unwrap() == inverse)
        {
            let mut related = e.families.related(&e.catalog, source);
            assert!(related.any(|f| f.dimension == inverse), "{source:?}");
        }
    }
    let p = Preferences::default();
    assert_eq!(
        keys(&e.rows(&e.amount("5 minute/kilometer", true), 3, &p)),
        ["minute/mile", "mile/hour", "kilometer/hour"]
    );
    // All numbers are hard to read, and those of a pace are the hardest.
    let rows = e.rows(&e.amount("2 light-speed", true), 9, &p);
    let fast = keys(&rows);
    assert!(
        fast.len() > 5
            && fast
                .iter()
                .rev()
                .take(2)
                .all(|key| key.starts_with("minute/"))
    );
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
    let usual = f.starters(&c, "*", &Preferences::default());
    for code in ["CHF", "JPY"] {
        let mut p = Preferences::default();
        p.local.insert(code.into());
        let mut expected = usual.clone();
        expected.retain(|k| k != code);
        expected.insert(0, code.into());
        assert_eq!(f.starters(&c, "*", &p), expected);
    }
    assert_eq!(usual.len(), 23);
    assert_eq!(
        usual[..8],
        [
            "USD",
            "EUR",
            "kilometer",
            "mile",
            "kilogram",
            "pound",
            "celsius",
            "fahrenheit"
        ]
    );
    assert_eq!(
        best(&[])[..8],
        [
            "USD",
            "EUR",
            "mile",
            "kilometer",
            "pound",
            "kilogram",
            "fahrenheit",
            "celsius"
        ]
    );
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
        let row = split(&conv, &value, &units, |_, n| Precision::Quantity.round(n)).unwrap();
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

struct Examples {
    catalog: Catalog,
    families: Families,
    rates: BTreeMap<String, Fraction>,
}

impl Examples {
    fn new() -> Self {
        let catalog = Catalog::load().unwrap();
        let families = Families::load(&catalog).unwrap();
        Self {
            catalog,
            families,
            rates: rates(),
        }
    }

    fn amount(&self, query: &str, written: bool) -> Amount {
        let (number, key) = query.split_once(' ').unwrap();
        let source = self.catalog.expression(key).unwrap();
        let conversion = self.catalog.conversion(&self.rates);
        let value = decimal(number).unwrap() * conversion.factor_of(&source).unwrap()
            + conversion.zero_of(&source);
        Amount {
            value,
            dimension: self.catalog.dimension(&source).unwrap(),
            source: Some(source.clone()),
            written,
            inputs: vec![source],
            parts: vec![],
        }
    }
    fn bare(&self, number: i64, dimension: &str) -> Amount {
        let sample = self.catalog.expression(dimension).unwrap();
        Amount {
            value: integer(number),
            dimension: self.catalog.dimension(&sample).unwrap(),
            source: None,
            written: false,
            inputs: vec![],
            parts: vec![],
        }
    }
    fn rows(&self, amount: &Amount, count: usize, prefs: &Preferences) -> Vec<Row> {
        self.families
            .rank(&self.catalog, &self.rates, amount, prefs, count)
    }
    fn quantities(&self, query: &str, written: bool, count: usize, prefs: &Preferences) -> String {
        let rows = self.rows(&self.amount(query, written), count, prefs);
        quantities(&rows)
    }
}

fn show(part: &Part, precision: i32) -> String {
    let value = finite_decimal(&significant(&part.value, precision)).unwrap();
    format!("{value} {}", key(&part.unit))
}
fn quantities(rows: &[Row]) -> String {
    rows.iter()
        .filter(|r| !r.key.contains('+'))
        .map(|r| show(r.parts.first().unwrap(), 4))
        .collect::<Vec<_>>()
        .join(", ")
}
fn often(units: &[&str]) -> Preferences {
    Preferences {
        uses: units
            .iter()
            .zip((1..=10).rev())
            .map(|(id, score)| (id.to_string(), f64::from(score)))
            .collect(),
        ..Default::default()
    }
}
fn keys(rows: &[Row]) -> Vec<&str> {
    rows.iter().map(|r| r.key.as_str()).collect()
}

#[test]
fn written_and_calculated_have_different_systems() {
    let e = Examples::new();
    let p = Preferences::default();
    for (query, count, expected) in [
        ("5 kilometer", 3, "3.107 mile, 5468 yard, 5000 meter"),
        ("5 mile", 3, "8.047 kilometer, 8047 meter, 8800 yard"),
        ("100 celsius", 9, "212 fahrenheit, 373.2 kelvin"),
        ("80 EUR", 9, "100 USD, 10000 JPY, 50 GBP, 500 CNY"),
        ("125 JPY", 9, "1.25 USD, 1 EUR, 0.625 GBP, 6.25 CNY"),
        ("1 gram", 1, "1000 milligram"),
        (
            "2 nanosecond",
            3,
            "0.002 microsecond, 0.000002 millisecond, 0.000000002 second",
        ),
        (
            "2 second",
            3,
            "2000 millisecond, 0.03333 minute, 2000000 microsecond",
        ),
        ("1e-30 meter", 1, "0.000000000000000000001 nanometer"),
        ("5 person", 9, "5 person"),
        (
            "30 mile/gallon",
            9,
            "7.84 liter-per-100-km, 12.75 kilometer/liter",
        ),
        ("1 rood", 2, "1012 meter^2, 1210 yard^2"),
        ("5 centigray", 2, "50 milligray, 5 rad"),
        ("60 revolution/minute", 1, "1 hertz"),
        ("2 hertz", 1, "120 revolution/minute"),
        ("0 kilometer", 2, "0 mile, 0 foot"),
        ("0 celsius", 9, "32 fahrenheit, 273.2 kelvin"),
        (
            "1 USD/foot^2/month",
            3,
            "12.17 USD/foot^2/year, 0.8 EUR/foot^2/month, 10.76 USD/meter^2/month",
        ),
    ] {
        assert_eq!(e.quantities(query, true, count, &p), expected, "{query}");
    }
    for (query, count, expected) in [
        ("8 kilometer", 3, "8 kilometer, 4.971 mile, 8000 meter"),
        ("100 USD", 9, "100 USD, 80 EUR, 10000 JPY, 50 GBP, 500 CNY"),
        ("1e40 meter", 1, "1057000000000000000000000 light-year"),
        ("4 joule/kilogram", 1, "4 joule/kilogram"),
        (
            "0.05 liter/kilometer",
            2,
            "5 liter-per-100-km, 47.04 mile/gallon",
        ),
        ("0 mile/gallon", 1, "0 mile/gallon"),
    ] {
        assert_eq!(e.quantities(query, false, count, &p), expected, "{query}");
    }
    let beats = e.quantities("5 beat/second", false, 3, &p);
    assert_eq!(
        beats.split_once(", ").unwrap().1,
        "5 hertz, 300 revolution/minute"
    );
    let frequency = e.rows(&e.bare(5, "hertz"), 9, &p);
    assert!(!frequency.is_empty() && !quantities(&frequency).contains("revolution"));
    let area = e.rows(&e.bare(12, "acre"), 9, &p);
    assert!(quantities(&area).split(", ").any(|a| a == "12 meter^2"));
    assert_eq!(
        quantities(&e.rows(&e.bare(12, "kilogram^2/meter"), 9, &p)),
        "12 kilogram^2/meter"
    );
}

#[test]
fn local_and_usage_hints_are_scoped_to_compatible_dimensions() {
    let e = Examples::new();
    let local = |q: &str, code: &str, fav: &[&str]| {
        let mut prefs = often(fav);
        prefs.local.insert(code.into());
        e.rows(&e.amount(q, true), 9, &prefs)
    };
    assert_eq!(
        keys(&local("80 EUR", "CHF", &[])),
        ["CHF", "USD", "JPY", "GBP", "CNY"]
    );
    assert_eq!(
        keys(&local("80 EUR", "GBP", &[])),
        ["GBP", "USD", "JPY", "CNY"]
    );
    assert_eq!(
        keys(&local("80 EUR", "CHF", &["GBP"]))[..3],
        ["GBP", "CHF", "USD"]
    );
    assert_eq!(
        keys(&local("5 USD/kilogram", "CHF", &[]))[0],
        "CHF/kilogram"
    );
    assert_eq!(
        keys(&local("5 kilometer", "CHF", &[])),
        keys(&local("5 kilometer", "EUR", &[]))
    );
    let prefs = Preferences {
        uses: vec![("USD".into(), 3.), ("CHF".into(), 2.), ("gram".into(), 1.)],
        ..Default::default()
    };
    assert_eq!(
        keys(&e.rows(&e.amount("20 USD", true), 9, &prefs)),
        ["CHF", "EUR", "JPY", "GBP", "CNY"]
    );
    let preferred = |q, unit| e.rows(&e.amount(q, true), 9, &often(&[unit]));
    assert_eq!(
        keys(&preferred("5 kilometer", "nautical-mile"))[0],
        "nautical-mile"
    );
    assert!(!keys(&preferred("5 joule", "newton-meter")).contains(&"newton-meter"));
    assert_eq!(
        quantities(&preferred("5 joule/kilogram", "gray")),
        e.quantities("5 joule/kilogram", true, 9, &Preferences::default())
    );
    assert_eq!(
        e.quantities("0 kilometer", true, 2, &often(&["yard"])),
        "0 yard, 0 mile"
    );
    let favourites = often(&["yard", "centimeter", "gram", "light-year"]);
    assert_eq!(
        e.quantities("5 meter", true, 3, &favourites),
        "5.468 yard, 16.4 foot"
    );
    assert_eq!(
        e.quantities("5 meter", false, 3, &favourites),
        "500 centimeter, 5.468 yard, 5 meter"
    );
    for (uses, expected) in [
        (3., "16.4 foot"),
        (20., "16.4 foot"),
        (40., "500 centimeter"),
    ] {
        let prefs = Preferences {
            uses: vec![("centimeter".into(), uses)],
            ..Default::default()
        };
        assert_eq!(e.quantities("5 meter", true, 1, &prefs), expected);
    }
    assert_eq!(
        e.quantities("2 kilogram", true, 1, &often(&["gram"])),
        "4.409 pound"
    );
}

#[test]
fn no_duplicate_or_unavailable_rows() {
    let mut e = Examples::new();
    let p = Preferences::default();
    e.rates.retain(|id, _| id == "EUR");
    assert_eq!(keys(&e.rows(&e.amount("5 USD", true), 5, &p)), ["EUR"]);
    for n in [1, 3, 50] {
        let rows = e.rows(&e.amount("5 kilometer", false), n, &p);
        let keys = keys(&rows);
        let distinct = keys.iter().collect::<std::collections::BTreeSet<_>>();
        assert_eq!(keys.len(), distinct.len());
        assert!(keys.len() == n || (n == 50 && keys.len() > 5));
    }
}

#[test]
fn rate_answers_preserve_dimensions_and_exchange_powers() {
    let e = Examples::new();
    let p = Preferences::default();
    for (query, unit, expected) in [
        ("2000 USD/acre", "USD/kilometer^2", "494200 USD/kilometer^2"),
        (
            "1 gallon/person",
            "meter^3/person",
            "0.003785 meter^3/person",
        ),
    ] {
        let rows = e.rows(&e.amount(query, true), 24, &p);
        let found = rows
            .iter()
            .filter(|row| row.key == unit)
            .map(|r| show(r.parts.first().unwrap(), 4))
            .collect::<Vec<_>>();
        assert_eq!(found, [expected]);
    }
    let mut units = 0;
    for unit in &e.catalog.units {
        if unit.scale.currency.is_some() || unit.dimension.is_none() {
            continue;
        }
        units += 1;
        for query in [
            format!("5 USD/{}", unit.id),
            format!("5 {}/person", unit.id),
        ] {
            let amount = e.amount(&query, true);
            for row in e.rows(&amount, 24, &p) {
                for part in row.parts {
                    assert_eq!(
                        e.catalog.dimension(&part.unit).unwrap(),
                        amount.dimension,
                        "{query}: {}",
                        row.key
                    );
                }
            }
        }
    }
    assert!(units > 100);
}

#[test]
fn combined_forms_need_two_parts_after_carries() {
    let e = Examples::new();
    for (query, expected) in [
        ("90 minute", "1 hour, 30 minute"),
        ("100000 second", "1 day, 3 hour, 46 minute, 40 second"),
        (
            "31556952 second",
            "52 week, 1 day, 5 hour, 49 minute, 12 second",
        ),
        (
            "788645.678 second",
            "1 week, 2 day, 3 hour, 4 minute, 5.678 second",
        ),
        ("-5400 second", "- 1 hour, 30 minute"),
        ("119.99999 second", ""),
        ("3659.99999 second", "1 hour, 1 minute"),
        ("61.00001 second", "1 minute, 1.00001 second"),
        ("4.5 second", ""),
        ("59.99999 second", ""),
        ("0 second", ""),
        ("2 week", ""),
        ("999.5 week", "999 week, 3 day, 12 hour"),
        ("1000.5 week", "1000 week, 3 day, 12 hour"),
        ("176 centimeter", "5 foot, 9.29 inch"),
        ("30 centimeter", ""),
        ("5 kilometer", "16404 foot, 2.39 inch"),
        ("75 kilogram", "165 pound, 5.55 ounce"),
        ("500 kilogram", "1102 pound, 4.98 ounce"),
        ("5 kilometer/hour", ""),
        ("20 celsius", ""),
    ] {
        let rows = e.rows(&e.amount(query, false), 9, &Preferences::default());
        let combined = rows
            .iter()
            .find(|row| row.key.contains('+'))
            .map(|row| {
                let parts = row
                    .parts
                    .iter()
                    .map(|p| show(p, 20))
                    .collect::<Vec<_>>()
                    .join(", ");
                if row.negative {
                    format!("- {parts}")
                } else {
                    parts
                }
            })
            .unwrap_or_default();
        assert_eq!(combined, expected, "{query}");
    }
}
