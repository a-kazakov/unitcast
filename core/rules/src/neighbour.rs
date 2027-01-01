//! Add descending units of one standard. A trailing number names a marked part or, after a conjunction, a fraction.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("neighbour", &[])
        .bind("", Adjacent(NEIGHBOUR, apply))
        .bind(
            "and",
            Infix(NEIGHBOUR, JOIN, |f| {
                if f.right_part {
                    Action::FractionalPart
                } else if f.descending {
                    Action::Join
                } else {
                    Action::Skip
                }
            }),
        )
        .bind("and-half", PartSuffix)
}

fn apply(f: &Facts) -> Action {
    use Action::*;
    if f.descending {
        Join
    } else if f.part_available && f.right_plain {
        Smaller
    } else {
        Skip
    }
}
