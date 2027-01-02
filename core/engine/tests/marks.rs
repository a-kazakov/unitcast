#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::panic, clippy::arithmetic_side_effects)]
//! A mark in the data that only a few units or languages need is a special case, and needs a line in the list of
//! allowed differences.
use super::guard::differences::{Case, differences, rows};
use std::collections::{BTreeMap, BTreeSet};
use unitcast_catalog::language_files;

const UNITS: &str = include_str!("../../data/units/units.txt");
/// A mark of `units.txt` has at least this many rows.
const ENOUGH_ROWS: usize = 8;
/// A key or a mark of the language files is in at least this many languages.
const ENOUGH_LANGUAGES: usize = 60;

fn lines(text: &str) -> impl Iterator<Item = &str> {
    text.lines()
        .filter(|line| !line.is_empty() && !line.starts_with('#'))
}

/// The traits, signs and columns of `units.txt`, once for every row.
fn marks_of_units(text: &str) -> Vec<&str> {
    let mut marks = vec![];
    for line in lines(text) {
        if let Some(mark @ ("&" | "%")) = line.get(..1) {
            marks.push(mark);
            continue;
        }
        let fields = line.split('|').collect::<Vec<_>>();
        let [_, dimension, factor, traits] = fields[..] else {
            panic!("a row of another form: {line}");
        };
        if dimension.contains('!') {
            marks.push("dimension;!rate");
        }
        if factor.contains('+') {
            marks.push("factor+zero");
        }
        for mark in traits.split('+').filter(|mark| *mark != "-") {
            marks.push(mark.split(':').next().unwrap());
        }
    }
    marks
}

/// The keys of `words.txt` and `calendar.txt` that have words in this language.
fn keys(text: &str) -> BTreeSet<&str> {
    lines(text)
        .filter_map(|line| line.split_once(": "))
        .filter(|(_, words)| *words != "-")
        .map(|(key, _)| key.split(' ').next().unwrap())
        .collect()
}

/// The signs before the rows of `units.txt` and `names.txt` of a language, and what follows the names of a row.
fn marks_of_names(text: &str) -> BTreeSet<&str> {
    lines(text)
        .flat_map(|line| {
            let sign = line
                .get(..1)
                .filter(|sign| !sign.contains(char::is_alphanumeric));
            let style = line
                .starts_with('&')
                .then(|| line.rsplit_once('|').map(|(_, style)| style))
                .flatten();
            // A leading mark introduces a qualifier. A mark on a
            // spelling gives its regional preference.
            let region = line
                .strip_prefix('@')
                .unwrap_or(line)
                .contains('@')
                .then_some("@region");
            [sign, style, region].into_iter().flatten()
        })
        .collect()
}

fn cases(file: &str, counts: BTreeMap<&str, usize>, enough: usize) -> Vec<Case> {
    counts
        .into_iter()
        .map(|(mark, count)| Case {
            pool: String::new(),
            pattern: file.into(),
            thing: mark.into(),
            language: "-".into(),
            shape: if count < enough { "rare" } else { "common" }.into(),
        })
        .collect()
}

fn count<'a>(marks: impl IntoIterator<Item = &'a str>) -> BTreeMap<&'a str, usize> {
    let mut counts = BTreeMap::new();
    for mark in marks {
        *counts.entry(mark).or_default() += 1;
    }
    counts
}

fn problems<'a>(cases: &[Case], rows: impl Iterator<Item = &'a str>) -> Vec<String> {
    let rules = BTreeMap::from([("", "common")]);
    differences("marks", cases, &rules, rows)
}

#[test]
fn marks_of_the_data_are_common() {
    let mut words = vec![];
    let mut names = vec![];
    for code in unitcast::language_codes() {
        let files = language_files(code).unwrap();
        words.push([files.words, files.calendar].join("\n"));
        names.push([files.units, files.names].join("\n"));
    }
    let words = count(words.iter().flat_map(|text| keys(text)));
    let names = count(names.iter().flat_map(|text| marks_of_names(text)));
    let all = [
        cases("units.txt", count(marks_of_units(UNITS)), ENOUGH_ROWS),
        cases("words", words, ENOUGH_LANGUAGES),
        cases("names", names, ENOUGH_LANGUAGES),
    ]
    .concat();
    let found = problems(&all, rows());
    assert!(
        found.is_empty(),
        "see core/data/test/differences.txt:\n{}",
        found.join("\n")
    );
}

#[test]
fn a_qualifier_cannot_mask_a_rare_region_suffix() {
    let names = count(
        ["@group|word *", "@group|word *\nsample|name@XX"]
            .into_iter()
            .flat_map(|text| marks_of_names(text)),
    );
    let all = cases("names", names, 2);
    let found = problems(&all, std::iter::empty());
    assert_eq!(
        found,
        ["marks | names | rare | @region | - | (the others are `common`)"]
    );
}

#[test]
fn a_new_trait_for_one_unit_is_found() {
    let text = format!("{UNITS}\nsmoot|L|1|si+bridge:harvard\n");
    let all = cases("units.txt", count(marks_of_units(&text)), ENOUGH_ROWS);
    let found = problems(&all, rows().filter(|row| row.contains("| units.txt |")));
    assert_eq!(
        found,
        ["marks | units.txt | rare | bridge | - | (the others are `common`)"]
    );
}

#[test]
fn a_mark_that_has_become_common_leaves_the_list() {
    let all = cases("units.txt", BTreeMap::from([("si", 36)]), ENOUGH_ROWS);
    let found = problems(
        &all,
        ["marks | units.txt | rare | si | - | a reason"].into_iter(),
    );
    assert!(
        found
            .iter()
            .any(|problem| problem.contains("change the list")),
        "{found:?}"
    );
}
