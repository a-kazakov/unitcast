//! An article supplies one in front of a unit. Between amounts it also introduces a divisor.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("article", &[])
        .bind("silent", Ignore)
        .bind("article", ImpliedOne)
        .bind("article", JoinUnits)
        .bind("each", JoinUnits)
        .bind("each", AmountEach)
        .bind("each", Infix(PRODUCT, PHRASE, apply))
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if !f.written_cancels
        && !f.right_duration
        && (f.right_price || f.right_rate || f.same || f.left_counted || f.right_counted)
    {
        Skip
    } else if f.right_plain || f.right_moment || f.left_moment {
        Reject
    } else if f.written_cancels {
        Multiply
    } else {
        Divide
    }
}
