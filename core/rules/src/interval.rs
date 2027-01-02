//! An interval spans two moments. Its start may be implicit and its endpoint may precede it on the clock.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("interval", &[])
        .bind("from", RangeStart)
        .bind("between", RangeStart)
        .bind("between", PairedRange)
        .bind("and", PairedRange)
        .bind("from-after", RangeStartSuffix)
        .bind("until-after", RangeEndSuffix)
        .bind("until", RangeEnd)
        .bind("range-clock", RangeMiddle)
        .bind("to", RangeMiddle)
        .bind("and", RangeMiddle)
        .bind("until", RangeMiddle)
}
