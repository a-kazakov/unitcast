//! A part can scale, increase or decrease its base. Prefix and suffix forms use the same operation.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("percent", &[])
        .bind("percent", Percentage)
        .bind("percent-before", LeadingPercentage)
        .bind("percent-off", DecreaseMark)
        .bind("percent-of", IncreaseMark)
        .bind("off-before", DecreasePrefix)
        .bind("off-after", DecreaseSuffix)
        .bind("tenths-left", RemainingTenths)
        .bind(
            "of",
            Infix(row!(PHRASE, Right, |f|
                scale: f.left_plain => Multiply,
                ratio: f.left_quantity && f.right_quantity && f.same => Divide,
            )),
        )
        .bind("of", ScalePart)
        .bind("of-reversed", ReverseScale)
        .bind("off", OptionalDecrease)
        .bind("of-reversed", Infix(SCALE))
        .bind("of-after", Postposed(SCALE))
        .bind(
            "off",
            Infix(row!(PHRASE, Right, |f|
                proportional: f.left_part => Decrease,
                trailing_part: !f.left_part && f.right_part => ReverseDecrease,
                fixed: !f.left_part && !f.right_part => ReverseSubtract,
            )),
        )
        .bind(
            "on",
            Infix(row!(PHRASE, Right, |f|
                proportional: f.left_part => Increase,
            )),
        )
}

const SCALE: &Relation = row!(PHRASE, Right, |_f| always: true => Multiply);
