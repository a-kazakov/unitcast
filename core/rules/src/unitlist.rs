//! Conjunctions and punctuation may separate units of a mixed target.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("unitlist", &[]).bind("and", TargetList)
}
