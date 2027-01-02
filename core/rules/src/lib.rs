#![forbid(unsafe_code)]
//! Context-sensitive productions registered by the engine.
// Each condition becomes a pure named predicate and a printable reduction.
macro_rules! row {
    ($level:ident, $assoc:ident, |$f:ident| $($name:ident: $guard:expr => $action:ident),+ $(,)?) => {
        &Relation {
            level: $level, association: Association::$assoc,
            reductions: &[$(Reduction {
                condition: stringify!($name),
                predicate: stringify!($guard),
                accepts: {fn $name($f:&Facts)->bool { $guard } $name},
                action: Action::$action,
            }),+],
        }
    };
}

// Shared constructions are independent of the role that introduces them.
macro_rules! spread {
    ($level:ident, $apply:ident, $quotient:ident, |$f:ident| $domain:expr $(, $skip:expr)?) => {
        row!($level, Left, |$f|
            distributes: $domain && $f.distributes() => $apply,
            missing_factor: $domain && !$f.distributes() && $f.counts_right => ReverseDivide,
            quotient: $domain && !$f.distributes() && !$f.counts_right => $quotient,
            $(outside_domain: $skip => Skip,)?
        )
    };
}

macro_rules! divisor {
    () => {
        row!(PRODUCT, Left, |f|
            cancels: f.amounts() && f.cancels => CancelDivisor,
            divisor: f.amounts() && !f.cancels => Divide,
        )
    };
}

mod adjacent;
mod article;
mod at;
mod by;
mod change;
mod choose;
mod conversion;
mod datetime;
mod interval;
mod into;
mod lasting;
mod mixed;
mod modulo;
mod neighbour;
mod notation;
mod numberword;
mod numeralbase;
mod over;
mod per;
mod percent;
mod period;
mod rate;
mod relative;
mod share;
mod than;
mod unitlist;
mod zonedifference;

pub fn rules() -> Vec<unitcast_parser::Rule> {
    vec![
        adjacent::rule(),
        article::rule(),
        at::rule(),
        by::rule(),
        change::rule(),
        choose::rule(),
        conversion::rule(),
        datetime::rule(),
        interval::rule(),
        into::rule(),
        lasting::rule(),
        mixed::rule(),
        modulo::rule(),
        neighbour::rule(),
        numberword::rule(),
        numeralbase::rule(),
        notation::rule(),
        over::rule(),
        per::rule(),
        percent::rule(),
        period::rule(),
        rate::rule(),
        relative::rule(),
        share::rule(),
        than::rule(),
        unitlist::rule(),
        zonedifference::rule(),
    ]
}
