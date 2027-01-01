//! A bare unit divides. A quantity cancels only a written denominator. Two bare units may ask for a count.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("per", &[])
        .bind("per", JoinUnits)
        .bind("per", UnitQuestion)
        .bind("how-many", UnitQuestion)
        .bind("per-after", UnitFirst)
        .bind("per", Infix(PRODUCT, PHRASE, apply))
        .bind(
            "per-after",
            Infix(PHRASE, PHRASE, |f| {
                if f.reverse_cancels {
                    Action::Multiply
                } else {
                    Action::ReverseDivide
                }
            }),
        )
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if f.right_plain || f.left_moment || f.right_moment {
        Reject
    } else if f.written_cancels {
        Multiply
    } else {
        Divide
    }
}
