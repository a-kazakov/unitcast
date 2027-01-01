#![forbid(unsafe_code)]
//! Context-sensitive productions registered by the engine.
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
mod whichday;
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
        whichday::rule(),
        zonedifference::rule(),
    ]
}
