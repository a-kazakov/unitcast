//! Move a moment backwards or forwards by a duration. Without a written moment the reference is supplied by the query.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("relative", &[])
        .bind(
            "after",
            Infix(PHRASE, PHRASE, |f| {
                if f.right_moment && !f.left_moment {
                    Action::Add
                } else {
                    Action::Reject
                }
            }),
        )
        .bind(
            "before",
            Infix(PHRASE, PHRASE, |f| {
                if f.right_moment && !f.left_moment {
                    Action::ReverseSubtract
                } else {
                    Action::Reject
                }
            }),
        )
        .bind(
            "from",
            Infix(PHRASE, PHRASE, |f| {
                if f.right_moment && !f.left_moment {
                    Action::Add
                } else {
                    Action::Reject
                }
            }),
        )
        .bind("ago", RelativeSuffix(false))
        .bind("ago-before", RelativePrefix(false))
        .bind("ahead-before", RelativePrefix(true))
        .bind("ahead-after", RelativeSuffix(true))
}
