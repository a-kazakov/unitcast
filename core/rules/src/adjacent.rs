//! A bare target at the end is legal when dimensions admit conversion.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("adjacent", &[]).bind("", AdjacentTarget)
}
