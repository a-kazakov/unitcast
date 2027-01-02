//! A percentage question can name the whole first or last. Two
//! quantities of one dimension describe a ratio even without a question.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("share", &[])
        .bind("share", AskShare)
        .bind("share-of", WholeFirst)
        .bind(
            "share-of",
            Infix(row!(CONVERSION, Left, |_f| always: true => Share)),
        )
        .bind(
            "share-after",
            Infix(row!(CONVERSION, Left, |_f| always: true => ReverseShare)),
        )
        .bind(
            "share-after",
            Postposed(row!(CONVERSION, Left, |_f| always: true => Share)),
        )
        .bind("out-of", Divisor)
        .bind(
            "out-of",
            Infix(row!(PHRASE, Right, |_f| always: true => Divide)),
        )
        .bind("of", ShareJoin)
}
