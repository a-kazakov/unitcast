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
    if f.right_plain || f.right_moment {
        Reject
    } else if f.written_cancels || f.reverse_cancels {
        Multiply
    } else if f.descending {
        Join
    } else if f.price_on_right && f.left_quantity {
        UnitPrice
    } else {
        Divide
    }
}
