//! Compare the following base to a relative change or fixed amount.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("than", &[])
        .bind(
            "more-than",
            Infix(row!(PHRASE, Left, |f|
                proportional: f.amounts() && f.left_part => Increase,
                fixed: f.amounts() && !f.left_part => ReverseAdd,
            )),
        )
        .bind(
            "less-than",
            Infix(row!(PHRASE, Left, |f|
                proportional: f.amounts() && f.left_part => Decrease,
                fixed: f.amounts() && !f.left_part => ReverseSubtract,
            )),
        )
}
