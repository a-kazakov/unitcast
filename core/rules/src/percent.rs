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
            Infix(PHRASE, PHRASE, |f| {
                if f.left_plain {
                    Action::Multiply
                } else {
                    Action::Reject
                }
            }),
        )
        .bind("of", ScalePart)
        .bind("of-reversed", ReverseScale)
        .bind("off", OptionalDecrease)
        .bind("of-reversed", Infix(PHRASE, PHRASE, |_| Action::Multiply))
        .bind("of-after", SuffixRelation(PHRASE, |_| Action::Multiply))
        .bind(
            "off",
            Infix(PHRASE, PHRASE, |f| {
                if !f.left_part && f.right_part {
                    Action::ReverseDecrease
                } else if f.left_part {
                    Action::Decrease
                } else {
                    Action::ReverseSubtract
                }
            }),
        )
        .bind(
            "on",
            Infix(PHRASE, PHRASE, |f| {
                if f.left_part && !f.right_percent {
                    Action::Increase
                } else {
                    Action::Reject
                }
            }),
        )
}
