#![forbid(unsafe_code)]
//! Context-sensitive productions registered by the engine.
mod adjacent;
mod article;
mod at;
mod by;
mod choose;
mod conversion;
mod datetime;
mod interval;
mod into;
mod lasting;
mod mixed;
mod modulo;
mod neighbour;
mod numberword;
mod numeralbase;
mod over;
mod per;
mod percent;
mod relative;
mod than;
mod unitlist;

pub fn rules() -> Vec<unitcast_parser::Rule> {
    vec![
        adjacent::rule(),
        article::rule(),
        at::rule(),
        by::rule(),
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
        over::rule(),
        per::rule(),
        percent::rule(),
        relative::rule(),
        than::rule(),
        unitlist::rule(),
    ]
}
