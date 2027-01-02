#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects)]

use std::collections::{BTreeMap, BTreeSet};
use unitcast_catalog::{Catalog, Turning, key};
use unitcast_number::{Fraction, One, Zero, decimal, integer};

#[test]
fn independent_definitions() {
    let catalog = Catalog::load().unwrap();
    let rates = BTreeMap::from([("EUR".into(), decimal("0.8").unwrap())]);
    let conversion = catalog.conversion(&rates);
    let expression = |id: &str| catalog.expression(id).unwrap();
    let factor = |id| conversion.factor_of(&expression(id)).unwrap();
    for relation in include_str!("data/relations.txt").lines() {
        let (lhs, rhs) = relation.split_once(" = ").unwrap();
        let (amount, unit) = rhs.split_once(' ').unwrap();
        assert_eq!(
            factor(lhs),
            decimal(amount).unwrap() * factor(unit),
            "{relation}"
        );
    }
    assert_eq!(conversion.factor_of(&expression("GBP/hour")), None);
    for (n, unit, expected) in [
        ("100", "celsius", "373.15"),
        ("212", "fahrenheit", "373.15"),
        ("80", "reaumur", "373.15"),
        ("671.67", "rankine", "373.15"),
        ("-273.15", "celsius", "0"),
        ("-459.67", "fahrenheit", "0"),
    ] {
        assert_eq!(
            decimal(n).unwrap() * factor(unit) + conversion.zero_of(&expression(unit)),
            decimal(expected).unwrap()
        );
    }
    let liters = Fraction::one() / factor("mile/gallon") / factor("liter-per-100-km");
    assert_eq!((liters * integer(1_000_000)).round(), integer(235214583));
    let speed = expression("revolution/minute");
    let frequency = expression("hertz");
    let turns = conversion.turn_factor(&speed, &frequency).unwrap();
    assert_eq!(
        integer(60) * factor("revolution/minute") * &turns,
        factor("hertz")
    );
    assert_eq!(
        turns * conversion.turn_factor(&frequency, &speed).unwrap(),
        Fraction::one()
    );
    assert_eq!(
        conversion.turn_factor(&speed, &expression("radian/second")),
        Some(Fraction::one())
    );
    for power in [-513, 513] {
        let cycles = expression(&format!("hertz^{power}"));
        let rotations = expression(&format!("radian^{power}/second^{power}"));
        assert_eq!(conversion.turn_factor(&cycles, &rotations), None);
        assert_eq!(conversion.turn_factor(&rotations, &cycles), None);
        assert_eq!(
            conversion.turn_factor(&rotations, &rotations),
            Some(Fraction::one())
        );
    }
}

#[test]
fn counted_things_have_no_physical_measure() {
    let catalog = Catalog::load().unwrap();
    let counted: Vec<_> = catalog
        .units
        .iter()
        .filter(|u| u.counted)
        .map(|u| u.id.as_str())
        .collect();
    assert_eq!(counted, ["person", "user", "item", "token", "piece"]);
}

#[test]
fn consistent_units() {
    let catalog = Catalog::load().unwrap();
    let unit = |id| catalog.unit(id).unwrap();
    let rates = BTreeMap::new();
    let conversion = catalog.conversion(&rates);
    let mut ids = BTreeSet::new();
    let mut dimensions = BTreeSet::new();
    assert!(catalog.units.len() > 900);
    assert_eq!(&catalog.angles[..2], ["radian", "degree"]);
    assert_eq!(catalog.circular, "radian");
    for a in &catalog.angles {
        for b in &catalog.angles {
            assert_eq!(
                unit(a).angle_group == unit(b).angle_group,
                unit(a).scale.factor == unit(b).scale.factor
            );
        }
    }
    for u in &catalog.units {
        assert!(ids.insert(&u.id));
        assert!(u.scale.factor > Fraction::zero());
        if let Some(rate) = &u.rate {
            assert_eq!(rate.numerator.quotient(&rate.denominator), u.dimension);
        }
        if u.traits.turning == Some(Turning::Angle) {
            assert!(catalog.angles.iter().any(|id| u.id.ends_with(id)));
        }
        if dimensions.insert(&u.dimension.0) {
            let base = catalog.base_units(&u.dimension).unwrap();
            assert_eq!(catalog.dimension(&base).unwrap(), u.dimension);
            assert_eq!(conversion.factor_of(&base), Some(Fraction::one()));
            assert!(conversion.zero_of(&base).is_zero());
        }
    }
    for (a, b) in [
        ("inch", "foot"),
        ("kilobyte", "kibibyte"),
        ("US-cent", "USD"),
    ] {
        assert!(unit(a).size_rank < unit(b).size_rank);
    }
    assert_eq!(unit("kilometer").scale.factor, integer(1000));
    assert_eq!(unit("week").traits.days, Some(7));
    assert_eq!(unit("century").traits.months, Some(1200));
    assert_eq!(unit("millicentury").traits.months, None);
    assert_eq!(
        key(&catalog.base_units(&unit("newton").dimension).unwrap()),
        "kilogram*meter/second^2"
    );
    assert_eq!(
        key(&catalog.expression("pound-force*foot").unwrap()),
        "foot*pound-force"
    );
    assert_eq!(
        key(&catalog.expression("USD/month/foot^2").unwrap()),
        "USD/foot^2/month"
    );
}

#[test]
fn formulas_agree_with_dimensions() {
    let catalog = Catalog::load().unwrap();
    let mut mismatches = Vec::new();
    for line in include_str!("../../data/units/units.txt")
        .lines()
        .filter(|line| !line.is_empty() && !line.starts_with(['#', '%']))
    {
        let mut fields = line.split('|');
        let id = fields.next().unwrap();
        let mut formula = fields.nth(1).unwrap().split('+').next().unwrap();
        let mut terms = vec![];
        let mut sign = 1;
        loop {
            let n = formula.find(['*', '/']).unwrap_or(formula.len());
            let (word, rest) = formula.split_at(n);
            if catalog.unit(word).is_some() {
                terms.push((word.to_owned(), sign));
            }
            if rest.is_empty() {
                break;
            }
            sign = if rest.starts_with('/') { -1 } else { 1 };
            formula = &rest[1..];
        }
        if !terms.is_empty()
            && catalog.dimension(&terms).unwrap() != catalog.unit(id).unwrap().dimension
        {
            mismatches.push(id);
        }
    }
    // The file has no name for the unit of the missing squared duration.
    assert_eq!(mismatches, ["slug"]);
}

#[test]
fn every_currency_in_use_has_the_part_of_its_standard() {
    let catalog = Catalog::load().unwrap();
    let mut without = vec![];
    for code in &catalog.currencies {
        let Some(part) = &catalog.unit(code).unwrap().part else {
            without.push(code.as_str());
            continue;
        };
        let part = catalog.unit(part).unwrap();
        assert_eq!(part.scale.currency.as_ref(), Some(code));
        let size = if "BHD JOD TND LYD OMR KWD".contains(code) {
            1000
        } else {
            100
        };
        assert_eq!(part.scale.factor, Fraction::one() / integer(size), "{code}");
    }
    let legal = include_str!("../../data/corpus/currencies-in-use.txt")
        .lines()
        .filter(|line| !line.starts_with('#'))
        .map(|line| line.split('|').next().unwrap())
        .collect::<BTreeSet<_>>();
    without.retain(|code| legal.contains(code));
    without.sort_unstable();
    assert_eq!(
        without.join(" "),
        "AFN ALL ANG BIF CLP DJF GNF IQD IRR ISK JPY KMF KPW KRW LAK LBP MGA MMK MRU PYG RSD RWF SOS SYP UGX VND VUV \
         XAF XOF XPF YER"
    );
}

#[test]
fn sets_and_lengths() {
    let catalog = Catalog::load().unwrap();
    assert!(catalog.sets.len() >= 5);
    let mut keys = BTreeSet::new();
    for set in &catalog.sets {
        assert!(keys.insert(&set.key));
        assert!(catalog.unit(&set.key).is_none());
        assert!(set.units.len() > 1);
        for pair in set.units.windows(2) {
            let a = catalog.unit(&pair[0]).unwrap();
            let b = catalog.unit(&pair[1]).unwrap();
            assert_eq!(a.dimension, b.dimension);
            assert!(a.size_rank > b.size_rank);
            let part = a.part.as_deref();
            assert!(
                catalog.sets.iter().any(|set| {
                    set.units
                        .windows(2)
                        .any(|next| next[0] == a.id && Some(next[1].as_str()) == part)
                }),
                "{} {part:?}",
                a.id
            );
        }
        let last_two = set.units.iter().rev().take(2).cloned().collect::<Vec<_>>();
        assert_eq!(catalog.unit_set_of(&last_two), Some(set));
        assert!(catalog.unit_set_of(&last_two[..1]).is_none());
    }
    assert!(
        catalog
            .unit_set_of(&["mile".into(), "foot".into()])
            .is_none()
    );
    let lengths = |id: &str| {
        catalog
            .variants(id)
            .map(|unit| {
                assert_eq!(unit.usual_id(), id);
                unit.length.as_ref().unwrap().days.clone()
            })
            .collect::<Vec<_>>()
    };
    let year = vec![
        integer(365),
        integer(366),
        decimal("365.25").unwrap(),
        decimal("365.2425").unwrap(),
    ];
    assert_eq!(lengths("year"), year);
    assert_eq!(
        lengths("decade"),
        year.iter().map(|d| d * integer(10)).collect::<Vec<_>>()
    );
    let mut months = vec![integer(30), integer(31), integer(28), integer(29)];
    months.extend(
        year.iter()
            .enumerate()
            .filter(|(i, _)| *i != 1)
            .map(|(_, d)| d / integer(12)),
    );
    assert_eq!(lengths("month"), months);
    assert!(catalog.unit("week").unwrap().length.is_none());
    assert_eq!(catalog.variants("week").count(), 1);
}

#[test]
fn counted_factors() {
    let catalog = Catalog::load().unwrap();
    let rates = BTreeMap::new();
    let conversion = catalog.conversion(&rates);
    let price = catalog.expression("USD/100 mile").unwrap();
    let simple = catalog.expression("USD/mile").unwrap();
    assert_eq!(
        catalog.dimension(&price).unwrap(),
        catalog.dimension(&simple).unwrap()
    );
    assert_eq!(key(&price), "USD/100 mile");
    assert_eq!(
        conversion.factor_of(&price).unwrap() * integer(100),
        conversion.factor_of(&simple).unwrap()
    );
    for invalid in [
        "USD/-1 mile",
        "USD/0 mile",
        "USD/1.5 mile",
        "USD/mile^-2147483648",
        "USD/mile^2147483647",
    ] {
        assert_eq!(catalog.expression(invalid), None);
    }
}

#[test]
fn compiled_scales_and_symbolic_powers_agree() {
    let c = Catalog::load().unwrap();
    let mut rates = BTreeMap::new();
    for code in &c.currencies {
        rates.insert(code.clone(), integer(1));
    }
    let conversion = c.conversion(&rates);
    let explicit = c.conversion(&rates).with_pi(unitcast_number::pi());
    for unit in &c.units {
        let factors = [(unit.id.clone(), 1)];
        assert_eq!(
            conversion.factor_of(&factors).as_ref(),
            Some(&unit.scale.factor),
            "{}",
            unit.id
        );
        assert_eq!(
            conversion.factor_of(&factors),
            explicit.factor_of(&factors),
            "{}",
            unit.id
        );
        assert_eq!(conversion.zero_of(&factors), explicit.zero_of(&factors));
        assert_eq!(
            conversion.factor_of(&[(unit.id.clone(), -1)]),
            Some(unit.scale.factor.recip())
        );
    }
    let circle = c.conversion(&rates).with_pi(integer(3));
    let turn = c.expression("revolution").unwrap();
    assert_eq!(circle.factor_of(&turn), Some(integer(6)));
    assert_eq!(
        circle.turn_factor(&c.expression("hertz").unwrap(), &turn),
        Some(integer(6))
    );
}

#[test]
fn indexes_keep_the_order_of_the_catalog() {
    let c = Catalog::load().unwrap();
    let mut ordered = c.units.iter().collect::<Vec<_>>();
    ordered.sort_by_key(|u| &u.scale.factor);
    for unit in &c.units {
        let id = &unit.id;
        assert_eq!(ordered[unit.size_rank as usize].id, unit.usual_id(), "{id}");
        assert!(
            c.variants(id).map(|u| &u.id).eq(c
                .units
                .iter()
                .filter(|u| u.usual_id() == unit.usual_id())
                .map(|u| &u.id)),
            "{id}"
        );
        assert!(
            c.followers(id).map(|u| &u.id).eq(c
                .units
                .iter()
                .filter(|u| u
                    .length
                    .as_ref()
                    .is_some_and(|d| &u.id == id || &d.decided_by == id))
                .map(|u| &u.id)),
            "{id}"
        );
        assert_eq!(
            c.has_absolute_zero(&unit.dimension),
            c.units
                .iter()
                .any(|u| u.arbitrary_zero && u.dimension == unit.dimension)
        );
    }
    assert!(c.variants("missing").next().is_none());
    assert!(c.followers("missing").next().is_none());
}
