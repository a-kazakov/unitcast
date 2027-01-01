//! Read written numerals with their decimal marks and scale-dependent trailing digits.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("numberword", &[])
        .bind("", WrittenNumeral)
        .bind("decimal-mark", DecimalMark)
        .bind("decimals-after", ShortDigits)
}
