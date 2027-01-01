//! A percentage question can name the whole first or last. Two
//! quantities of one dimension describe a ratio even without a question.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("share", &[])
        .bind("share", AskShare)
        .bind("share-of", WholeFirst)
        .bind("share-of", Infix(CONVERSION, SUM, |_| Action::Share))
        .bind(
            "share-after",
            Infix(CONVERSION, SUM, |_| Action::ReverseShare),
        )
        .bind("share-after", SuffixRelation(CONVERSION, |_| Action::Share))
        .bind("out-of", Divisor)
        .bind("out-of", Infix(PHRASE, PHRASE, |_| Action::Divide))
        .bind("of", ShareJoin)
}
