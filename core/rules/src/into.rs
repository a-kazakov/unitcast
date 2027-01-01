//! A direction followed by a target converts the whole expression.
use unitcast_parser::Rule;

pub(super) fn rule() -> Rule {
    Rule::new("into", &[]).conversion("into")
}
