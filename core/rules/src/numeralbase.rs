//! Number formats. A radix may be a word or a number after the base marker.
//! A request for a fraction selects a reduced numerator and denominator.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("numeralbase", &[])
        .bind("fraction-format", RationalFormat)
        .bind("base", RadixPrefix)
        .bind("radix", RadixLiteral)
}
