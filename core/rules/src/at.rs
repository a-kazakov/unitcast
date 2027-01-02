//! Join a day and clock, or apply a rate. When both sides match, use the written side. A bare amount prices one unit.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("at", &[])
        .bind("at", LeadingRate)
        .bind("at", WholeSums)
        .bind("at", MakesTotal)
        .bind("at-after", MakesTotal)
        .bind("at", Infix(APPLY))
        .bind("at-after", Postposed(APPLY))
}

const APPLY: &Relation = row!(PRODUCT, Left, |f|
    calendar_join: f.left_day && f.right_clock => CombineMoment,
    denominator: direction(f) == Some(Direction::Forward) => ApplyRightRate,
    numerator: direction(f) == Some(Direction::Inverse) => Divide,
    total: direction(f) == Some(Direction::Reverse) => ReverseDivide,
    implicit_base: direction(f) == Some(Direction::Implicit) => UnitPrice,
);

#[derive(PartialEq)]
enum Direction {
    Forward,
    Inverse,
    Reverse,
    Implicit,
}

fn direction(f: &Facts) -> Option<Direction> {
    use Direction::*;
    if !f.amounts() || f.right_plain && !f.right_rate {
        return None;
    }
    if f.left_plain && !f.left_rate {
        return Some(Forward);
    }
    if f.left_rate && !f.right_rate {
        return match (f.reverse_numerator, f.cancels) {
            (true, false) => Some(Reverse),
            (true, true) if f.reverse_exact_above => Some(Reverse),
            (_, true) => Some(Forward),
            _ => None,
        };
    }
    match (f.numerator, f.denominator) {
        (true, true) if f.left_rate => None,
        (true, true) if f.exact_below => Some(Forward),
        (true, true) if f.exact_above => Some(Inverse),
        (true, true) => None,
        (true, false) => Some(Inverse),
        (false, true) if f.right_rate => Some(Forward),
        _ if !f.right_written => Some(Implicit),
        _ => None,
    }
}
