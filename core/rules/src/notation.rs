//! A fraction or a Roman numeral is a target for a dimensionless value.
//! A canonical numeral of at least two letters is also a literal, behind
//! any registered spelling of a unit with the same letters.
use unitcast_parser::{Production::*, Rule};

pub(super) fn rule() -> Rule {
    Rule::new("notation", &[])
        .bind("", RomanLiteral)
        .bind("roman", RomanFormat)
        .bind("fraction", RationalFormat)
}
