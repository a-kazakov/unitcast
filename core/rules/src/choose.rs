//! Take the number of unordered choices from two numbers.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("choose", &[]).bind("choose", Infix(PHRASE, UNARY, |_| Action::Choose))
}
