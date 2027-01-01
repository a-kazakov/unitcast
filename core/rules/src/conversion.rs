//! A bare unit gives a target. With amounts, cancel either denominator or divide.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("conversion", &[])
        .conversion("in")
        .conversion("to")
        .conversion("how-many")
        .bind("in-unit", TargetForm)
        .bind("in", Infix(CONVERSION, SUM, apply))
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if f.left_plain || f.left_moment || f.right_moment || f.right_plain {
        Skip
    } else if f.cancels || f.reverse_cancels {
        Multiply
    } else {
        Divide
    }
}
