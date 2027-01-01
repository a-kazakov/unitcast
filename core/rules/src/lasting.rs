//! An amount shifts a rate to a total if one side cancels. A total over a rate gives the missing amount.
//! A count of recipients before a total asks for the share of each.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("lasting", &[])
        .bind("for", Lasting)
        .bind("for", WholeSums)
        .bind("for", MakesTotal)
        .bind("for-after", MakesTotal)
        .bind("for", Divisor)
        .bind("for", Infix(PRODUCT, PHRASE, apply))
        .bind("for-after", SuffixRelation(PRODUCT, apply))
}

fn apply(f: &Facts) -> Action {
    if f.split_total {
        Action::ReverseDivide
    } else if f.left_plain && !f.cancels {
        Action::Reject
    } else {
        f.spread()
    }
}
