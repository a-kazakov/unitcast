//! An article supplies one in front of a unit. Between amounts it also introduces a divisor.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("article", &[])
        .bind("silent", Ignore)
        .bind("article", ImpliedOne)
        .bind("article", JoinUnits)
        .bind("each", JoinUnits)
        .bind("each", AmountEach)
        .bind("each", WholeProduct(split_rate))
        .bind("each", Infix(PRODUCT, PHRASE, apply))
}

// Taking only the numerator of a rate can hide an ambiguous total.
fn split_rate(f: &Facts) -> bool {
    f.counts_left && !f.written_cancels
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if split_rate(f) {
        Reject
    } else if !f.written_cancels && (f.right_price || f.right_rate || f.right_counted) {
        Skip
    } else if f.right_plain || f.right_moment || f.left_moment {
        Reject
    } else if f.written_cancels {
        Multiply
    } else {
        Divide
    }
}
