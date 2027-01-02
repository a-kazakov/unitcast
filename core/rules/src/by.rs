//! A connector shared with division can multiply a scalar count.
//! A final measured side can supply its unit to earlier numbers. A percentage
//! is a share of the amount and never a side.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("by", &[])
        .bind("by", SharedInfix("per", COUNT))
        .bind("by", SharedInfix("over", COUNT))
        .bind("by", Sides)
        .bind(
            "by",
            Infix(row!(PHRASE, Left, |f|
                shared_unit: f.amounts() && f.left_plain && !f.left_percent && !f.right_plain && !f.right_implied => EqualSides,
                independent: f.amounts() && (f.left_percent || f.right_plain || f.left_plain && f.right_implied || !f.left_plain && f.same) => Multiply,
            )),
        )
}

const COUNT: &Relation = row!(PRODUCT, Left, |f|
    scale: f.left_plain && f.amounts() => Multiply,
);
