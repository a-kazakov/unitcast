#![forbid(unsafe_code)]
// Every file keeps its own helpers, as if it were a binary of its own.
#![allow(clippy::duplicate_mod, clippy::unwrap_used)]

#[path = "allowed_differences.rs"]
mod allowed_differences;
#[path = "android.rs"]
mod android;
#[path = "buttons.rs"]
mod buttons;
#[path = "clock_context.rs"]
mod clock_context;
#[path = "clock_sources.rs"]
mod clock_sources;
#[path = "clock_words.rs"]
mod clock_words;
#[path = "conversions.rs"]
mod conversions;
#[path = "copies.rs"]
mod copies;
#[path = "corpus.rs"]
mod corpus;
#[path = "countdown_zones.rs"]
mod countdown_zones;
#[path = "dates.rs"]
mod dates;
#[path = "elapsed_intervals.rs"]
mod elapsed_intervals;
#[path = "engine.rs"]
mod engine;
#[path = "support/engines.rs"]
pub mod engines;
#[path = "examples.rs"]
mod examples;
#[path = "expressions.rs"]
mod expressions;
#[path = "formula.rs"]
mod formula;
#[path = "fuzz.rs"]
mod fuzz;
#[path = "grouped.rs"]
mod grouped;
#[path = "guard.rs"]
mod guard;
#[path = "languages.rs"]
mod languages;
#[path = "local_names.rs"]
mod local_names;
#[path = "marks.rs"]
mod marks;
#[path = "names.rs"]
mod names;
#[path = "operator_names.rs"]
mod operator_names;
#[path = "product_menus.rs"]
mod product_menus;
#[path = "rates.rs"]
mod rates;
#[path = "stored_choices.rs"]
mod stored_choices;
#[path = "sums.rs"]
mod sums;
#[path = "values.rs"]
mod values;
#[path = "support/vocabulary.rs"]
pub mod vocabulary;
#[path = "weekday_intervals.rs"]
mod weekday_intervals;
#[path = "zone_endpoints.rs"]
mod zone_endpoints;

#[test]
fn every_test_file_belongs_to_a_binary() {
    let manifest = include_str!("../Cargo.toml");
    for entry in std::fs::read_dir("tests").unwrap() {
        let name = entry.unwrap().file_name().into_string().unwrap();
        assert!(
            !name.ends_with(".rs")
                || manifest.contains(&format!("path = \"tests/{name}\""))
                || include_str!("all.rs").contains(&format!("#[path = \"{name}\"]")),
            "add {name} to tests/all.rs"
        );
    }
}
