#![forbid(unsafe_code)]
//! Numeric configuration compiled once for all callers. Each table stays
//! beside the grammar or catalog data whose behaviour it governs.

pub mod parser {
    include!(concat!(env!("OUT_DIR"), "/weights.rs"));
}

pub mod catalog {
    include!(concat!(env!("OUT_DIR"), "/catalog.rs"));
}
