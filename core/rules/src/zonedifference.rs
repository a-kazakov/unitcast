//! Compare the two places at noon on the caller's current date.
//! The opening and connecting words are optional.
use unitcast_parser::{Production::*, Rule};

pub(super) fn rule() -> Rule {
    Rule::new("zone-difference", &[])
        .bind("zone-difference", ZoneDifference)
        .bind("between", ZoneOpening)
        .bind("from", ZoneOpening)
        .bind("of", ZoneOpening)
        .bind("and", ZoneConnector)
        .bind("to", ZoneConnector)
}
