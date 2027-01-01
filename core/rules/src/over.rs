//! Multiply when a denominator cancels in either direction. Otherwise divide the quantities.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("over", &[]).bind("over", Infix(PRODUCT, PHRASE, apply))
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if f.left_moment || f.right_moment || f.right_plain {
        Reject
    } else if f.cancels || f.reverse_cancels {
        Multiply
    } else {
        Divide
    }
}
