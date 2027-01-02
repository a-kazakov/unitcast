//! Complete each family from its plain spellings. Keep existing readings in
//! table order, including the language's preferred version of a shared word.
use crate::{Catalog, MalformedTable, Result, lines, list};
use std::collections::{BTreeMap, BTreeSet};
use unitcast_number::One;
use unitcast_parser::{UnitReading, UnitSpelling, folded_key};

struct Member {
    id: &'static str,
    regions: Vec<String>,
    metric: bool,
    patterns: Vec<&'static str>,
}

fn member(text: &'static str, qualifiers: &[(&str, &'static str)]) -> Result<Member> {
    let mut fields = text.split(':');
    let key = fields.next().ok_or(MalformedTable)?;
    let (id, regions) = key.split_once('@').unwrap_or((key, ""));
    let regions = regions.split_terminator('+').map(String::from).collect();
    let mut patterns = vec![];
    let mut metric = false;
    for class in fields {
        metric |= class == "metric";
        let before = patterns.len();
        for (_, forms) in qualifiers.iter().filter(|(tag, _)| *tag == class) {
            patterns.extend(list(forms));
        }
        if before == patterns.len() || patterns.iter().any(|s| s.matches('*').count() != 1) {
            return Err(MalformedTable);
        }
    }
    Ok(Member {
        id,
        regions,
        metric,
        patterns,
    })
}

fn unqualified<'a>(name: &'a str, patterns: &[&str]) -> Option<&'a str> {
    patterns
        .iter()
        .filter_map(|pattern| {
            let (start, end) = pattern.split_once('*')?;
            let plain = name.strip_prefix(start)?.strip_suffix(end)?;
            (!plain.is_empty()).then_some(plain)
        })
        .min_by_key(|name| name.len())
}

fn family(items: &mut Vec<UnitSpelling>, members: &[Member], specific: &BTreeSet<String>) {
    let mut names = BTreeMap::new();
    let mut present = BTreeSet::new();
    for (index, item) in items.iter_mut().enumerate() {
        let [(id, 1)] = item.reading.factors.as_slice() else {
            continue;
        };
        let Some(member) = members.iter().find(|m| m.id == id) else {
            continue;
        };
        if !item.written_after || !item.reading.count.is_one() {
            continue;
        }
        let text = item.text.as_str();
        present.insert((text.to_owned(), member.id));
        if specific.contains(&text.to_lowercase()) {
            continue;
        }
        let plain = unqualified(text, &member.patterns).unwrap_or(text);
        if plain == text {
            item.regions.extend_from_slice(&member.regions);
            names.insert(plain.to_owned(), index);
        } else {
            // Qualified words keep their ordinary case-insensitive input
            // even when the printed symbol has already reserved the text.
            item.qualified = true;
            item.case_sensitive = false;
            if !specific.contains(&plain.to_lowercase()) {
                names.entry(plain.to_owned()).or_insert(index);
            }
        }
    }
    for (plain, index) in names {
        let Some(mut spelling) = items.get(index).cloned() else {
            continue;
        };
        // A plain name known only from a qualified one adds choices,
        // and another language that writes it leads.
        let derived = spelling.text != plain;
        spelling.name = false;
        spelling.qualified = false;
        spelling.regions.clear();
        // A region chooses between the customary versions. A word that is
        // established for the metric one means that everywhere.
        let metric = members
            .iter()
            .any(|m| m.metric && present.contains(&(plain.clone(), m.id)));
        for member in members {
            spelling.reading = UnitReading::single(member.id);
            if present.insert((plain.clone(), member.id)) {
                let mut shared = spelling.clone();
                shared.text.clone_from(&plain);
                shared.unlikely |= derived;
                if !metric {
                    shared.regions.extend_from_slice(&member.regions);
                }
                items.push(shared);
            }
            for pattern in &member.patterns {
                let text = pattern.replace('*', &plain);
                if present.insert((text.clone(), member.id)) {
                    let mut qualified = spelling.clone();
                    qualified.qualified = true;
                    qualified.case_sensitive = false;
                    qualified.unlikely = false;
                    qualified.exact_alternative = false;
                    qualified.text = text;
                    items.push(qualified);
                }
            }
        }
    }
}

// A rate can have a spelling of its own, such as `mpg`. With the plain name of
// the first member it has a reading for each of the others too. With a
// qualifier, which can be anywhere in it, it keeps its one standard.
fn rates(items: &mut Vec<UnitSpelling>, members: &[Member], specific: &BTreeSet<String>) {
    let Some((first, others)) = members.split_first() else {
        return;
    };
    let marks = first
        .patterns
        .iter()
        .flat_map(|pattern| pattern.split('*'))
        .map(str::trim)
        .filter(|mark| !mark.is_empty())
        .collect::<Vec<_>>();
    let mut shared = vec![];
    for item in items.iter() {
        let factors = &item.reading.factors;
        if matches!(factors.as_slice(), [(_, 1)])
            || !factors.iter().any(|(id, _)| id == first.id)
            || specific.contains(&item.text.to_lowercase())
            || marks.iter().any(|mark| item.text.contains(mark))
        {
            continue;
        }
        for member in others {
            let mut rate = item.clone();
            rate.name = false;
            for (id, _) in &mut rate.reading.factors {
                if id == first.id {
                    member.id.clone_into(id);
                }
            }
            if !first.metric {
                rate.regions.extend_from_slice(&member.regions);
            }
            shared.push(rate);
        }
    }
    items.extend(shared);
}

// Expand each abbreviated word independently. A decimal point has
// digits on both sides and belongs to the number.
fn punctuation(text: &str, stops: &[char], endings: &[char]) -> BTreeSet<String> {
    let mut forms = BTreeSet::from([String::new()]);
    let mut rest = text;
    while let Some((at, mark)) = rest.match_indices(stops).next() {
        let (head, suffix) = rest.split_at(at);
        let tail = suffix.strip_prefix(mark).unwrap_or_default();
        let mut separators = vec![mark.to_owned()];
        let decimal = head.ends_with(|c: char| c.is_ascii_digit())
            && tail.starts_with(|c: char| c.is_ascii_digit());
        let internal = mark.contains(endings) && tail.starts_with(char::is_alphabetic);
        if !decimal && !internal {
            separators.push(String::new());
            if !tail.is_empty() {
                separators.push(format!("{mark} "));
            }
            // Dropping a stop inside a word does not create a new word boundary.
            if tail.starts_with(' ') {
                separators.push(" ".into());
            }
        }
        forms = forms
            .into_iter()
            .flat_map(|prefix| {
                separators
                    .iter()
                    .map(move |separator| format!("{prefix}{head}{separator}"))
            })
            .collect();
        rest = tail.trim_start();
    }
    forms.into_iter().map(|s| s + rest).collect()
}

// Keep the original punctuation ahead of generated abbreviations. No
// spelling is reserved across meanings, so a collision remains selectable.
pub(crate) fn abbreviations(
    items: &mut Vec<UnitSpelling>,
    qualifiers: &[(&str, &str)],
    catalog: &Catalog,
) {
    let signs = |kind: &str| {
        qualifiers
            .iter()
            .filter(|(tag, _)| *tag == kind)
            .flat_map(|(_, marks)| marks.chars())
            .collect::<Vec<_>>()
    };
    let endings = signs("final-stops");
    let mut marks = signs("stops");
    marks.extend(&endings);
    let stops = marks.as_slice();
    let mut known = BTreeSet::new();
    let mut forms = vec![];
    for item in items.iter().filter(|s| s.text.contains(stops)) {
        for form in punctuation(&item.text, stops, &endings) {
            let text = form.trim();
            let sides = (item.written_before, item.written_after);
            if !text.is_empty()
                && text != item.text
                && known.insert((text.to_owned(), &item.reading, sides))
            {
                forms.push((text.to_owned(), folded_key(text), item));
            }
        }
    }
    let mut explicit = forms
        .iter()
        .map(|(_, folded, _)| (folded.as_str(), vec![]))
        .collect::<BTreeMap<_, _>>();
    for item in items.iter().filter(|s| !s.text.contains(stops)) {
        if let Some(rows) = explicit.get_mut(folded_key(&item.text).as_str()) {
            rows.push((item.text.to_lowercase(), &item.reading));
        }
    }
    let mut added = vec![];
    let mut composed = BTreeMap::new();
    for (text, folded, item) in &forms {
        let lower = text.to_lowercase();
        let rows = explicit.get(folded.as_str()).into_iter().flatten();
        if rows
            .clone()
            .any(|(row, reading)| *row == lower && **reading == item.reading)
        {
            continue;
        }
        // An accent can be left out of the other spelling, but not added.
        let collides = rows
            .clone()
            .any(|(row, _)| *row == lower || lower == *folded);
        let mut alias = (*item).clone();
        alias.text.clone_from(text);
        alias.name = false;
        alias.abbreviated = true;
        let powers = powers(items, text, &item.reading);
        if collides || !powers.is_empty() {
            // Next to another unit one length of a month or a year is enough.
            if is_special_length(&item.reading, catalog) {
                continue;
            }
            alias.unlikely = true;
            alias.exact_alternative = true;
        }
        composed.extend(
            powers
                .into_iter()
                .map(|p| ((p.text.clone(), p.reading.clone()), p)),
        );
        added.push(alias);
    }
    items.extend(composed.into_values());
    items.extend(added);
}

fn is_special_length(reading: &UnitReading, catalog: &Catalog) -> bool {
    reading
        .factors
        .iter()
        .filter_map(|(id, _)| catalog.unit(id))
        .any(|unit| unit.id != unit.usual_id())
}

// The symbols that give the same letters with a written power. They are
// usually composed while reading, so they need rows of their own to compete.
fn powers(items: &[UnitSpelling], text: &str, reading: &UnitReading) -> Vec<UnitSpelling> {
    let Some((symbol, power)) = [('²', 2), ('³', 3)]
        .into_iter()
        .find_map(|(sign, power)| Some((text.strip_suffix(sign)?, power)))
    else {
        return vec![];
    };
    items
        .iter()
        .filter(|s| s.text == symbol && s.written_after)
        .filter_map(|s| {
            let [(id, 1)] = s.reading.factors.as_slice() else {
                return None;
            };
            let mut raised = s.clone();
            raised.text = text.to_owned();
            raised.name = false;
            raised.reading.factors = vec![(id.clone(), power)];
            (raised.reading != *reading).then_some(raised)
        })
        .collect()
}

pub(crate) fn expand(
    items: &mut Vec<UnitSpelling>,
    qualifiers: &[(&str, &'static str)],
    catalog: &Catalog,
) -> Result<()> {
    let specific = qualifiers
        .iter()
        .filter(|(tag, _)| *tag == "only")
        .flat_map(|(_, forms)| list(forms))
        .map(str::to_lowercase)
        .collect();
    for row in lines(include_str!("../../data/units/versions.txt")) {
        let members = list(row)
            .map(|s| member(s, qualifiers))
            .collect::<Result<Vec<_>>>()?;
        let first = members
            .first()
            .and_then(|m| catalog.unit(m.id))
            .ok_or(MalformedTable)?;
        if members.len() < 2
            || members.iter().any(|m| {
                catalog
                    .unit(m.id)
                    .is_none_or(|u| u.dimension != first.dimension)
            })
        {
            return Err(MalformedTable);
        }
        family(items, &members, &specific);
        rates(items, &members, &specific);
    }
    Ok(())
}
