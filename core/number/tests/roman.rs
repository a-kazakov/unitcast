#![forbid(unsafe_code)]
use unitcast_number::roman;

#[test]
fn canonical_numerals_round_trip() {
    for n in 1..=3999 {
        let text = roman::encode(n);
        assert_eq!(text.as_deref().and_then(roman::decode), Some(n));
    }
    for (n, s) in [(1, "I"), (4, "IV"), (14, "XIV"), (3999, "MMMCMXCIX")] {
        assert_eq!(roman::encode(n).as_deref(), Some(s));
    }
    for bad in ["", "IIII", "VX", "IC", "MMMM", "xiv", "MIX2", "ABC"] {
        assert_eq!(roman::decode(bad), None);
    }
    for n in [0, 4000, u32::MAX] {
        assert_eq!(roman::encode(n), None)
    }
}
