#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::panic, clippy::arithmetic_side_effects)]
//! The form of the list of allowed differences, and proof that the comparison finds each kind of violation.
use super::guard::differences::{Case, Languages, rows};
use std::collections::BTreeMap;

/// How many names the lines of each finding have, if it will be removed or is still to be decided. The numbers only get
/// smaller: a new difference is repaired, or it has a reason that is a property of the thing.
const FINDINGS: &[(&str, usize)] = &[
    ("APP-6", 3),
    ("APP-12", 5),
    ("APP-14", 101),
    ("APP-19", 3),
    ("ENGINE-1", 56),
    ("ENGINE-2", 203),
    ("ENGINE-3", 122),
    ("ENGINE-4", 102),
    ("ENGINE-5", 102),
    ("ENGINE-9", 4),
    ("ENGINE-10", 3),
    ("ENGINE-18", 430),
    ("ENGINE-33", 204),
    ("GUARD-1", 4),
    ("GUARD-2", 9),
    ("GUARD-3", 11),
    ("GUARD-4", 23),
    ("LANG-3", 11),
    ("LANG-8", 133),
    ("LANG-9", 9),
    ("LANG-20", 9),
    ("LANG-22", 96),
    ("LANG-25", 3),
    ("LANG-26", 4),
    ("PARSE-1", 109),
    ("PARSE-2", 110),
    ("PARSE-3", 113),
    ("PARSE-4", 164),
    ("PARSE-5", 53),
    ("PARSE-6", 29),
    ("PARSE-7", 104),
    ("PARSE-8", 30),
    ("PARSE-15", 12),
];

const CHECKS: &[&str] = &[
    "line", "buttons", "digits", "copies", "sums", "targets", "words", "versions", "numbers",
    "marks", "sources",
];

/// The number of names in a field. `*` counts as many, and fewer with each exception.
fn size(names: &str) -> usize {
    match names.strip_prefix('*') {
        Some(others) => 100 - others.matches(" -").count(),
        None => names.split("; ").count(),
    }
}

/// The id of the finding in `to remove ENGINE-1: a reason`.
fn finding(reason: &str) -> Option<&str> {
    let text = reason
        .strip_prefix("to remove ")
        .or_else(|| reason.strip_prefix("to decide "))?;
    let (id, _) = text.split_once(": ").unwrap();
    Some(id)
}

#[test]
fn every_line_has_a_check_and_a_reason() {
    let mut findings = BTreeMap::new();
    for row in rows() {
        let fields = row.split(" | ").collect::<Vec<_>>();
        let [check, pattern, _, things, languages, reason] = fields[..] else {
            panic!("six fields are needed: {row}");
        };
        assert!(CHECKS.contains(&check), "an unknown check: {row}");
        assert!(reason.split(' ').count() > 3, "no reason: {row}");
        if let Some(id) = finding(reason) {
            *findings.entry(id).or_insert(0) += size(pattern) + size(things) + size(languages);
        }
    }
    assert_eq!(
        findings,
        FINDINGS.iter().copied().collect(),
        "the list only gets shorter: after a repair, lower the number in FINDINGS"
    );
}

fn case(thing: &str, shape: &str) -> Case {
    Case {
        pool: "pool".into(),
        pattern: "7 {a}".into(),
        thing: thing.into(),
        language: "sw".into(),
        shape: shape.into(),
    }
}

/// Four things with the usual shape, and one without it.
fn cases() -> Vec<Case> {
    let mut cases = ["smoot", "cubit", "league", "rod"]
        .map(|thing| case(thing, "usual"))
        .to_vec();
    cases.push(case("span", "other"));
    cases
}

fn problems<'a>(cases: &[Case], rows: impl Iterator<Item = &'a str>) -> Vec<String> {
    super::guard::differences::problems("line", cases, rows, Languages::All)
}

#[test]
fn a_listed_difference_is_allowed() {
    for row in [
        "line | 7 {a} | other | span | sw | a reason",
        "line | * | other | * -smoot -cubit -league -rod | * | a reason",
    ] {
        assert_eq!(problems(&cases(), [row].into_iter()), [""; 0]);
    }
}

#[test]
fn a_new_difference_is_found_as_a_line_for_the_list() {
    assert_eq!(
        problems(&cases(), std::iter::empty()),
        ["line | 7 {a} | other | span | sw | (the others are `usual`)"]
    );
}

#[test]
fn lines_that_no_longer_match_are_found() {
    for (row, expected) in [
        (
            "line | 7 {a} | third | span | sw | a reason",
            "change the list",
        ),
        (
            "line | 7 {a} | other | span; rod | sw | a reason",
            "change the list",
        ),
        (
            "line | 7 {a} | other | * | sw | a reason",
            "change the list",
        ),
        (
            "line | 7 {a} | other; third | span | sw | a reason",
            "remove `third`",
        ),
        (
            "line | 7 {a} | other | span; ell | sw | a reason",
            "remove `ell`",
        ),
        (
            "line | * | other | * -smoot -cubit -league -rod -ell | * | a reason",
            "remove `ell`",
        ),
        (
            "line | 7 {a} | other | span | * -fr | a reason",
            "remove `fr`",
        ),
        (
            "line | 7 {a}; 8 {a} | other | span | sw | a reason",
            "remove `8 {a}`",
        ),
        (
            "line | 8 {a} | other | span | sw | a reason",
            "remove `the whole line`",
        ),
    ] {
        let found = problems(&cases(), [row].into_iter());
        assert!(
            found.iter().any(|p| p.contains(expected)),
            "{row}: {found:?}"
        );
    }
}

#[test]
fn two_lines_for_one_difference_are_found() {
    let row = "line | 7 {a} | other | span | sw | a reason";
    let found = problems(&cases(), [row, row].into_iter());
    assert!(
        found.iter().any(|p| p.contains("change the list")),
        "{found:?}"
    );
}

#[test]
fn a_pool_without_a_majority_is_found() {
    let cases = [case("smoot", "usual"), case("span", "other")];
    let found = problems(&cases, std::iter::empty());
    assert!(
        matches!(&found[..], [one] if one.contains("no majority")),
        "{found:?}"
    );
}
