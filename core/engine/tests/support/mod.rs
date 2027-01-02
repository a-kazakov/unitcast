#![allow(clippy::unwrap_used)]
use unitcast::*;
use unitcast_catalog::locale_of;

pub use crate::engines::engine;

pub fn request(language: &str) -> Request {
    Request::new(
        locale_of(language).unwrap(),
        "2026-12-30T05:36:00Z".parse().unwrap(),
        "America/Los_Angeles",
        Rates::parse(include_str!("../../../data/corpus/rates-usd.json")).unwrap(),
    )
}
