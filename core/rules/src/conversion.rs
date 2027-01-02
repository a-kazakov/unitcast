//! A bare unit gives a target. With amounts, cancel either denominator or divide.
//! Paired particles can close the source expression and the target respectively.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("conversion", &[])
        .conversion("in")
        .conversion("to")
        .conversion("how-many")
        .bind("in-unit", TargetForm)
        .bind("source-after", SourceEnd)
        .bind("target-after", TargetEnd)
        .bind(
            "in",
            Infix(spread!(
                CONVERSION,
                Multiply,
                Divide,
                |f| measured(f),
                !measured(f)
            )),
        )
}

fn measured(f: &Facts) -> bool {
    f.left_quantity && f.right_quantity
}
