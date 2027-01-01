//! Multiply sides of a common dimension. A final written side can supply units to earlier numbers.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("by", &[])
        .bind("by", Sides)
        .bind("by", Infix(PHRASE, UNARY, apply))
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if f.left_moment || f.right_moment || !f.left_plain && !f.right_plain && !f.same {
        Reject
    } else if f.left_plain && f.side {
        EqualSides
    } else {
        Multiply
    }
}
