//! A bare unit divides. A quantity cancels a matching denominator. Two bare units may ask for a count.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("per", &[])
        .bind("per", JoinUnits)
        .bind("per", UnitQuestion)
        .bind("how-many", UnitQuestion)
        .bind("per-after", UnitFirst)
        .bind("per", Infix(divisor!()))
        .bind(
            "per-after",
            Infix(row!(PHRASE, Right, |f|
                cancels: f.amounts() && f.reverse_cancels => CancelDivisor,
                divisor: f.amounts() && !f.reverse_cancels => ReverseDivide,
            )),
        )
}
