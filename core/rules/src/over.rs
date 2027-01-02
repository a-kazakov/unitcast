//! Multiply when a denominator cancels in either direction. Otherwise divide the quantities.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("over", &[])
        .bind("over", WholeSums)
        .bind("over", Divisor)
        .bind(
            "over",
            Infix(spread!(PRODUCT, ApplyRate, Divide, |f| f.amounts())),
        )
}
