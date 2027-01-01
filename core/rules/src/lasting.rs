//! An amount shifts a rate to a total if one side cancels. A total over a rate gives the missing amount.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("lasting", &[])
        .bind("for", Lasting)
        .bind("for", WholeSums)
        .bind("for", Infix(PRODUCT, PHRASE, apply))
        .bind("for-after", SuffixRelation(apply))
}

fn apply(f: &Facts) -> Action {
    if f.left_plain && !f.cancels {
        Action::Reject
    } else {
        f.spread()
    }
}
