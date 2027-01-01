//! Number formats. A radix may be a word or a number after the base marker.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("numeralbase", &[])
        .bind("base", RadixPrefix)
        .bind("radix", RadixLiteral)
}
