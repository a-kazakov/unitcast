#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

#[allow(dead_code)]
#[path = "../compile.rs"]
mod compile;

#[test]
fn data_rows_are_validated_before_becoming_constants() {
    let data = "# score\nBASE -20\nOFFSET 0\nFACTOR 0.125 f64\n";
    assert_eq!(
        compile::constants(data, "i32").unwrap(),
        "pub const BASE: i32 = -20;\npub const OFFSET: i32 = 0;\npub const FACTOR: f64 = 0.125;\n"
    );
    for invalid in [
        "BASE 1\nBASE 2",
        "BASE",
        "BASE 1 extra argument",
        "BASE 0.3",
        "BASE 2147483648",
        "BASE 2 usize;",
        "BASE -2 usize",
        "BASE inf f64",
        "BASE NaN f64",
        "BASE 1;panic!()",
        "BASE: 3",
    ] {
        assert!(compile::constants(invalid, "i32").is_err(), "{invalid}");
    }
}

#[test]
fn ranking_coefficients_and_currency_limits_stay_in_domain() {
    use unitcast_policy::catalog::*;
    const {
        assert!(MINIMUM_QUOTES > 0);
        assert!(PRECIOUS_PRICE > 0);
        assert!(READABLE_LIMIT > 1.);
        assert!(WITHIN_GROUP_POWER > 0. && WITHIN_GROUP_POWER < READABILITY_POWER);
        assert!(DECIMAL_SHIFT > 0. && DECIMAL_SHIFT < 1.);
        assert!(CALCULATED_FORM > 1.);
        assert!(SYSTEM_MISMATCH > 0. && SYSTEM_MISMATCH < 1.);
    }
}
