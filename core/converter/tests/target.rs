#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
//! A target shows a known value. It can fail but never changes the value.
use unitcast_catalog::{Catalog, ScaleError, factors, factors_of};
use unitcast_converter::Measured;
use unitcast_number::{Error, Scalar, decimal, integer};
use unitcast_parser::{Span, Target, UnitFactor};

fn units(text: &str) -> Vec<UnitFactor> {
    factors_of(text)
        .unwrap()
        .into_iter()
        .map(|(id, power)| UnitFactor::new(&id, power, Span::default()))
        .collect()
}

/// An amount like `5 mile/hour` counted for a target. EUR has a rate, GBP has none.
fn number(amount: &str, target: &Target) -> Result<Scalar, ScaleError> {
    let catalog = Catalog::load().unwrap();
    let rates = [("EUR".to_owned(), decimal("0.8").unwrap())].into();
    let conversion = catalog.conversion(&rates);
    let (count, unit) = amount.split_once(' ').unwrap_or((amount, ""));
    let unit = factors(&units(unit));
    let count = Scalar::from(decimal(count).unwrap());
    let zero = conversion.zero_of(&unit).into();
    let value = count.mul(&conversion.size(&unit)?)?.add(&zero)?;
    Measured {
        conversion: &conversion,
        value: &value,
        dimension: &catalog.dimension(&unit).unwrap(),
        unit,
    }
    .number_for(target)
}

#[test]
fn units_share_the_dimension_or_its_inverse() {
    for (amount, target, a, b) in [
        ("20 fahrenheit", "celsius", -20, 3),
        ("5 EUR", "USD", 25, 4),
        ("10 kilometer/hour", "hour/kilometer", 1, 10),
        ("3 second", "hertz", 1, 3),
        ("180 degree", "revolution", 1, 2),
        ("60 revolution/minute", "hertz", 1, 1),
    ] {
        let number = number(amount, &Target::Unit(units(target))).unwrap();
        let expected = integer(a) / integer(b);
        assert_eq!(number.exact_fraction(), Some(expected), "{amount} {target}");
    }
    let economy = Target::Unit(units("liter-per-100-km"));
    assert!(number("0 mile/gallon", &economy).unwrap().is_infinite());
    let other = Target::Unit(units("second"));
    let error = number("5 meter", &other).unwrap_err();
    assert_eq!(error, ScaleError::Number(Error::OutOfDomain));
    for target in [
        Target::Unit(units("GBP")),
        Target::Units(vec![units("USD"), units("GBP")]),
    ] {
        let error = number("10 EUR", &target).unwrap_err();
        assert_eq!(error, ScaleError::MissingRate);
    }
}

#[test]
fn notations_count_the_value_within_their_limits() {
    let roman = Target::Roman(String::new());
    let fraction = Target::Rational(String::new());
    for (amount, target, expected) in [
        ("1", &roman, "1"),
        ("3999", &roman, "3999"),
        ("-0.000001", &fraction, "-0.000001"),
        ("1000001", &fraction, "1000001"),
        ("2 radian", &roman, "2"),
        ("0.25", &Target::NumberBase(2), "0.25"),
        ("0.25", &Target::Percent, "25"),
    ] {
        let number = number(amount, target).unwrap();
        assert_eq!(number.exact_fraction(), decimal(expected).ok(), "{amount}");
    }
    for (amount, target) in [
        ("0", &roman),
        ("2.5", &roman),
        ("4000", &roman),
        ("90 degree", &roman),
        ("0.0000001", &fraction),
        ("5", &Target::Date),
    ] {
        let error = number(amount, target).unwrap_err();
        assert_eq!(error, ScaleError::Number(Error::OutOfDomain), "{amount}");
    }
}
