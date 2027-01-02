//! Take the number of unordered choices from two numbers.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("choose", &[]).bind(
        "choose",
        Infix(row!(PHRASE, Left, |_f| always: true => Choose)),
    )
}
