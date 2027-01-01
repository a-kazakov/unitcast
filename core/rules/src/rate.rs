//! Ask for one unit whose size varies. The question may follow the unit.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("rate", &[])
        .bind("rate", AskRate)
        .bind("of", RateJoin)
        .bind("from", RateJoin)
        .bind("for", RateJoin)
}
