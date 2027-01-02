//! An amount shifts a rate to a total if one side cancels. A total over a rate gives the missing amount.
use unitcast_parser::{Production::*, *};

const SPREAD: &Relation = spread!(PRODUCT, ApplyLeftRate, Divide, |f| f.amounts());

pub(super) fn rule() -> Rule {
    Rule::new("lasting", &[])
        .bind("for", Lasting)
        .bind("for", WholeSums)
        .bind("for", MakesTotal)
        .bind("for-after", MakesTotal)
        .bind("for", Divisor)
        .bind("for", Infix(SPREAD))
        .bind("for-after", Postposed(SPREAD))
}
