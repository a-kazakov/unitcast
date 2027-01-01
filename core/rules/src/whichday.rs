//! A weekday question either precedes a date expression or names its target.
use unitcast_parser::{Production::*, Rule};

pub(super) fn rule() -> Rule {
    Rule::new("which-weekday", &[]).bind("which-weekday", WeekdayQuestion)
}
