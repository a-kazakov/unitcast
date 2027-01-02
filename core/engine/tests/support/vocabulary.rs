#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
//! Which words of a query mean something else in a language. Without one, the language cannot change the query.
use std::collections::{BTreeMap, BTreeSet};
use std::sync::OnceLock;
use unitcast_catalog::{Catalog, language_files};
use unitcast_parser::UnitReading;

type Units = BTreeMap<String, BTreeSet<UnitReading>>;

/// The words of a text in lowercase, and its signs.
pub fn words_of(text: &str) -> BTreeSet<String> {
    let text = text.to_lowercase();
    let words = text.split(|c: char| !c.is_alphabetic());
    let signs = text.split(|c: char| c.is_alphanumeric() || c.is_whitespace());
    let all = words.chain(signs).filter(|word| !word.is_empty());
    all.map(str::to_owned).collect()
}

fn units(code: &str) -> Units {
    let catalog = Catalog::load().unwrap();
    let spellings = catalog.language(code).unwrap().spellings(&catalog).unwrap();
    let mut units = Units::new();
    for s in spellings {
        units
            .entry(s.text.to_lowercase())
            .or_default()
            .insert(s.reading);
    }
    units
}

/// What a language has for rules, dates and places.
fn rule_phrases(code: &str) -> Vec<String> {
    let files = language_files(code).unwrap();
    // The places of English are in the list of the world.
    let places = std::fs::read_to_string(format!("../data/language/{code}/places.txt"));
    let places = places.unwrap_or_default();
    let rows = files.words.lines().chain(files.calendar.lines());
    let phrases = rows.filter(|row| !row.starts_with('#'));
    let phrases = phrases.filter_map(|row| row.split_once(": ").map(|(_, phrases)| phrases));
    let places = places.lines().filter(|row| !row.starts_with('#'));
    let phrases = phrases
        .chain(places)
        .flat_map(|row| row.split(['|', ';', ',']));
    let phrases = phrases.map(|phrase| phrase.replace('_', " "));
    // A dash stands for no phrase.
    phrases.filter(|phrase| phrase.trim() != "-").collect()
}

pub fn rule_words(code: &str) -> BTreeSet<String> {
    let phrases = rule_phrases(code).into_iter();
    phrases.flat_map(|phrase| words_of(&phrase)).collect()
}

/// The phrases that mean something else in a language than in English, or nothing in English.
pub struct Phrases(BTreeMap<String, Vec<BTreeSet<String>>>);

impl Phrases {
    pub fn of(code: &str) -> Self {
        static ENGLISH: OnceLock<Units> = OnceLock::new();
        let english = ENGLISH.get_or_init(|| units("en"));
        let is_new = |text: &String, readings: &BTreeSet<_>| {
            english
                .get(text)
                .is_none_or(|known| !known.is_superset(readings))
        };
        let names = units(code)
            .into_iter()
            .filter(|(text, readings)| is_new(text, readings));
        let names = names.map(|(text, _)| text).collect::<Vec<_>>();
        let rules = rule_phrases(code);
        let mut phrases = BTreeMap::<_, Vec<_>>::new();
        for phrase in rules.iter().chain(&names) {
            let words = words_of(phrase);
            if let Some(word) = words.iter().max_by_key(|word| word.len()) {
                phrases.entry(word.clone()).or_default().push(words);
            }
        }
        Self(phrases)
    }

    /// Those with all their words in this text.
    pub fn within(&self, words: &BTreeSet<String>) -> Vec<String> {
        let phrases = words.iter().filter_map(|word| self.0.get(word)).flatten();
        let phrases = phrases.filter(|phrase| phrase.is_subset(words));
        phrases
            .map(|phrase| phrase.iter().cloned().collect::<Vec<_>>().join(" "))
            .collect()
    }
}
