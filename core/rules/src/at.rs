//! Join a day and clock, or apply a rate. When both sides match, use the written side. A bare amount prices one unit.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("at", &[])
        .bind("at", LeadingRate)
        .bind("at", WholeSums)
        .bind("at", MakesTotal)
        .bind("at-after", MakesTotal)
        .bind("at", Infix(PRODUCT, PHRASE, apply))
        .bind("at-after", SuffixRelation(PRODUCT, apply))
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if f.left_day && f.right_clock {
        return CombineMoment;
    }
    if f.left_moment || f.right_moment || f.right_plain && !f.right_rate {
        return Reject;
    }
    if f.left_rate && f.right_rate && f.numerator && f.denominator {
        return Reject;
    }
    if f.left_rate && !f.right_rate {
        if f.reverse_numerator && f.reverse_exact_above {
            return ReverseDivide;
        }
        if f.cancels {
            return Multiply;
        }
        if f.reverse_numerator {
            return ReverseDivide;
        }
    }
    match (f.numerator, f.denominator) {
        (true, true) if !f.left_plain => {
            if f.exact_below {
                Multiply
            } else if f.exact_above {
                Divide
            } else {
                Reject
            }
        }
        (true, false) => Divide,
        (_, true) if f.right_rate => Multiply,
        _ if f.left_rate || f.right_written => Reject,
        _ if f.left_plain => Multiply,
        _ => UnitPrice,
    }
}
