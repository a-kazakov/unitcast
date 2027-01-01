//! An amount shifts a rate to a total if one side cancels. A total over a rate gives the missing amount.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("lasting", &[])
        .bind("for", Lasting)
        .bind("for", Infix(PRODUCT, PHRASE, apply))
        .bind("for-after", SuffixRelation(apply))
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if f.left_plain && !f.cancels || f.left_moment || f.right_moment {
        Reject
    } else if f.left_rate && f.reverse_numerator && f.reverse_exact_above {
        ReverseDivide
    } else if f.cancels || f.reverse_cancels {
        Multiply
    } else if f.left_rate && f.reverse_numerator {
        ReverseDivide
    } else {
        Divide
    }
}
