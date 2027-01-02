//! Move a moment backwards or forwards by a duration. Without a written moment the reference is supplied by the query.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    let forward = Infix(row!(PHRASE, Right, |f|
        offset: f.right_moment && !f.left_moment => Add,
    ));
    Rule::new("relative", &[])
        .bind("after", forward)
        .bind(
            "before",
            Infix(row!(PHRASE, Right, |f|
                offset: f.right_moment && !f.left_moment => ReverseSubtract,
            )),
        )
        .bind("from", forward)
        .bind("ago", RelativeSuffix(false))
        .bind("ago-before", RelativePrefix(false))
        .bind("ahead-before", RelativePrefix(true))
        .bind("ahead-after", RelativeSuffix(true))
}
