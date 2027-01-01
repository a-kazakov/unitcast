//! The percentage change from an initial quantity to a final one uses
//! the initial quantity as the denominator.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("change", &[])
        .bind("percent-change", ChangePercent)
        .bind("from", ChangeStart)
        .bind("between", ChangeStart)
        .bind("of", ChangeStart)
        .bind("to", ChangeMiddle)
        .bind("until", ChangeMiddle)
        .bind("and", ChangeMiddle)
}
