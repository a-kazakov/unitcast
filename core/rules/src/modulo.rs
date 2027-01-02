//! The remainder has the dimension of the operands and binds as a factor.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("modulo", &[]).bind(
        "modulo",
        Infix(row!(PRODUCT, Left, |_f| always: true => Modulo)),
    )
}
