#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects)]
use unitcast_number::*;

#[test]
fn finite_decimal_input_is_exact_and_bounded() {
    assert_eq!(
        decimal("0.1").unwrap() + decimal(".2").unwrap(),
        decimal("3e-1").unwrap()
    );
    assert_eq!(decimal("-5.50E+2").unwrap(), integer(-550));
    assert_eq!(
        decimal("1e-4000").unwrap() * decimal("1e4000").unwrap(),
        Fraction::one()
    );
    for bad in ["", ".", "-", "1e", "2.4.5", "0_0", "1e++2", "1e999999999"] {
        assert!(decimal(bad).is_err(), "{bad}");
    }
    assert_eq!(
        pi(),
        decimal("3.14159265358979323846264338327950288419716939937510582097494459").unwrap()
    );
}

#[test]
fn mathematical_names_are_stable_data_keys() {
    for f in Function::ALL {
        assert_eq!(format!("{f:?}").parse(), Ok(*f));
    }
    for c in Constant::ALL {
        assert_eq!(format!("{c:?}").parse(), Ok(*c));
    }
    assert!("".parse::<Function>().is_err());
}

#[test]
fn only_terminating_fractions_have_an_ungrouped_literal() {
    assert_eq!(
        finite_decimal(&(integer(-7) / integer(40))).as_deref(),
        Some("-0.175")
    );
    assert_eq!(finite_decimal(&(integer(1) / integer(3))), None);
}

#[test]
fn long_literals_are_accepted_before_value_limits_are_checked() {
    assert!(decimal(&"9".repeat(19_000)).is_ok());
    assert!(decimal("1e99999").is_ok());
    assert!(decimal("1e-100000").is_ok());
    assert!(decimal("1e100001").is_err());
    assert!(decimal("1.0e100001").is_ok());
    assert!(decimal("1.0e-100000").is_err());
    assert!(decimal("1e-100001").is_err());
}

#[test]
fn rounding_keeps_a_bounded_number_of_significant_digits() {
    assert_eq!(
        significant(&(integer(365) / integer(12)), 10),
        decimal("30.41666667").unwrap()
    );
    assert_eq!(significant(&integer(15), i32::MIN), integer(20));
    assert_eq!(significant(&integer(15), i32::MAX), integer(15));
}
