//! An article supplies one before a unit. A distributive word divides by
//! the next amount or multiplies when that amount cancels a denominator.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("article", &[])
        .bind("silent", Ignore)
        .bind("article", ImpliedOne)
        .bind("article", JoinUnits)
        .bind("each", JoinUnits)
        .bind("each", AmountEach)
        .bind("each", Infix(divisor!()))
}
