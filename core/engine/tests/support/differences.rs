#![forbid(unsafe_code)]
//! Things of one kind are treated alike: the most frequent shape is the rule, and every other
//! one needs a line in the list of allowed differences. Its header explains the lines.
use std::collections::{BTreeMap, BTreeSet};

const LIST: &str = include_str!("../../../data/test/differences.txt");

/// What one thing looks like in one place.
#[derive(Clone, Debug)]
pub struct Case {
    /// The cases with the same rule.
    pub pool: String,
    pub pattern: String,
    pub thing: String,
    pub language: String,
    pub shape: String,
}

type NameOf = fn(&Case) -> &str;

struct Line<'a> {
    pattern: &'a str,
    shape: &'a str,
    things: &'a str,
    languages: &'a str,
}

/// `*` is everything, `* -a -b` is everything else, and other names stand for themselves.
fn has(names: &str, name: &str) -> bool {
    match names.strip_prefix('*') {
        Some(others) => !others.split(" -").any(|n| n == name),
        None => names.split("; ").any(|n| n == name),
    }
}

impl<'a> Line<'a> {
    fn of(check: &str, row: &'a str) -> Option<Self> {
        let fields = row.split(" | ").collect::<Vec<_>>();
        let [name, pattern, shape, things, languages, _] = fields.try_into().ok()?;
        (name == check).then_some(Self {
            pattern,
            shape,
            things,
            languages,
        })
    }

    fn covers(&self, case: &Case) -> bool {
        has(self.pattern, &case.pattern)
            && has(self.things, &case.thing)
            && has(self.languages, &case.language)
    }

    /// Names in the line that no case needs, also those after `* -`.
    fn unused(&self, cases: &[Case]) -> Vec<&'a str> {
        let fields: [(&str, NameOf); 4] = [
            (self.pattern, |c| &c.pattern),
            (self.shape, |c| &c.shape),
            (self.things, |c| &c.thing),
            (self.languages, |c| &c.language),
        ];
        let shape = 1;
        let mut unused = vec![];
        for (i, (names, name_of)) in fields.into_iter().enumerate() {
            let names = match names.strip_prefix('*') {
                Some(others) => others.split(" -").skip(1).collect::<Vec<_>>(),
                None => names.split("; ").collect(),
            };
            for name in names {
                // The case that the line is for, or would be for without the exception.
                let is_used = cases.iter().any(|case| {
                    name_of(case) == name
                        && fields.iter().enumerate().all(|(j, (names, name_of))| {
                            [i, shape].contains(&j) || has(names, name_of(case))
                        })
                });
                if !is_used {
                    unused.push(name);
                }
            }
        }
        if !cases.iter().any(|c| self.covers(c)) {
            unused.push("the whole line");
        }
        unused
    }
}

pub fn rows() -> impl Iterator<Item = &'static str> {
    LIST.lines()
        .filter(|row| !row.is_empty() && !row.starts_with('#'))
}

/// Whether a row has the name of this thing and of this language, as the ones that differ or as the ones that do not.
pub fn is_named(check: &str, pattern: &str, thing: &str, language: &str) -> bool {
    let names =
        |list: &str, name: &str| list.split("; ").chain(list.split(" -")).any(|n| n == name);
    rows().filter_map(|row| Line::of(check, row)).any(|line| {
        let is_about =
            names(line.languages, language) || line.shape.contains("; ") && line.languages == "*";
        has(line.pattern, pattern) && names(line.things, thing) && is_about
    })
}

/// The differences that are not in the `rows`, as lines for the list, and the rows without a difference. The most
/// frequent shape of a pool is its rule.
pub fn problems<'a>(
    check: &str,
    cases: &[Case],
    rows: impl Iterator<Item = &'a str>,
) -> Vec<String> {
    let mut problems = vec![];
    let rows = rows.collect::<Vec<_>>();
    let lines = rows
        .iter()
        .filter_map(|row| Line::of(check, row))
        .collect::<Vec<_>>();
    // What a line allows has no vote, unless there is nothing else.
    let mut pools = BTreeMap::<&str, [BTreeMap<&str, usize>; 2]>::new();
    for case in cases {
        let is_listed = lines.iter().any(|line| line.covers(case));
        let counts = &mut pools.entry(&case.pool).or_default()[usize::from(is_listed)];
        *counts.entry(&case.shape).or_default() += 1;
    }
    let pools = pools.into_iter().map(|(pool, [free, listed])| {
        let counts = if free.is_empty() { listed } else { free };
        (pool, counts)
    });
    let mut rules = BTreeMap::new();
    for (pool, counts) in pools {
        let all = counts.values().sum::<usize>();
        match counts.iter().find(|(_, n)| **n * 2 > all) {
            Some((rule, _)) => {
                rules.insert(pool, *rule);
            }
            None => problems.push(format!("{check}, {pool}: no majority among {counts:?}")),
        }
    }
    problems.extend(differences(check, cases, &rules, rows.into_iter()));
    problems
}

/// The same with a known rule for each pool.
pub fn differences<'a>(
    check: &str,
    cases: &[Case],
    rules: &BTreeMap<&str, &str>,
    rows: impl Iterator<Item = &'a str>,
) -> Vec<String> {
    let mut problems = vec![];
    let lines = rows
        .filter_map(|row| Line::of(check, row))
        .collect::<Vec<_>>();
    for line in &lines {
        for unused in line.unused(cases) {
            problems.push(format!(
                "{check}: remove `{unused}`, no case needs it: {}",
                line.things
            ));
        }
    }
    let mut new = BTreeMap::<_, BTreeSet<_>>::new();
    for case in cases {
        let Some(&rule) = rules.get(case.pool.as_str()) else {
            continue;
        };
        let listed = lines
            .iter()
            .filter(|line| line.covers(case))
            .map(|line| line.shape)
            .collect::<Vec<_>>();
        let is_right = if case.shape == rule {
            listed.is_empty()
        } else {
            listed.len() == 1 && has(listed[0], &case.shape)
        };
        if is_right {
            continue;
        }
        if listed.is_empty() {
            new.entry((&case.pattern, &case.shape, rule, &case.thing))
                .or_default()
                .insert(case.language.as_str());
        } else {
            problems.push(format!(
                "{check}: change the list, `{}` with {} in {} is `{}`, the others are `{rule}`, \
                 the list has {listed:?}",
                case.pattern, case.thing, case.language, case.shape
            ));
        }
    }
    // One line for the things that differ in the same languages.
    let mut joined = BTreeMap::<_, Vec<_>>::new();
    for ((pattern, shape, rule, thing), languages) in new {
        joined
            .entry((pattern, shape, rule, languages))
            .or_default()
            .push(thing.as_str());
    }
    for ((pattern, shape, rule, languages), things) in joined {
        let languages = languages.into_iter().collect::<Vec<_>>().join("; ");
        problems.push(format!(
            "{check} | {pattern} | {shape} | {} | {languages} | (the others are `{rule}`)",
            things.join("; ")
        ));
    }
    problems
}
