//! Compare the following base to a relative change or fixed amount.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("than", &[])
        .bind(
            "more-than",
            Infix(PHRASE, PHRASE, |f| {
                if f.left_moment || f.right_moment {
                    Action::Reject
                } else if f.left_part {
                    Action::Increase
                } else {
                    Action::ReverseAdd
                }
            }),
        )
        .bind(
            "less-than",
            Infix(PHRASE, PHRASE, |f| {
                if f.left_moment || f.right_moment {
                    Action::Reject
                } else if f.left_part {
                    Action::Decrease
                } else {
                    Action::ReverseSubtract
                }
            }),
        )
}
