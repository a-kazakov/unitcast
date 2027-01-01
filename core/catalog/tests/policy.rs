#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

#[allow(dead_code)]
#[path = "../../policy.rs"]
mod policy;

#[test]
fn data_rows_are_validated_before_becoming_constants() {
    let data = "# score\nBASE -20\nOFFSET 0\nFACTOR 0.125 f64\n";
    assert_eq!(
        policy::constants(data, "i32").unwrap(),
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
        assert!(policy::constants(invalid, "i32").is_err(), "{invalid}");
    }
}
