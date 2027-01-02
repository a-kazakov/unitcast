//! A percentage question can name the whole first or last. Two
//! quantities of one dimension describe a ratio even without a question.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("share", &[])
        .bind("share", AskShare)
        .bind("share-of", WholeFirst)
        .bind(
            "share-of",
            Infix(row!(QUERY, Left, |_f| always: true => Divide)),
        )
        .bind(
            "share-after",
            Infix(row!(QUERY, Left, |_f| always: true => ReverseDivide)),
        )
        .bind(
            "share-after",
            Postposed(row!(QUERY, Left, |_f| always: true => Divide)),
        )
        .bind("out-of", Divisor)
        .bind(
            "out-of",
            Infix(row!(PHRASE, Right, |_f| always: true => Divide)),
        )
        .bind("of", ShareJoin)
}
