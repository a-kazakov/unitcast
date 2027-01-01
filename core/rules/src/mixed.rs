//! A whole followed by a fractional part is a single magnitude before units.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("mixed", &[]).bind("", MixedNumeral)
}
