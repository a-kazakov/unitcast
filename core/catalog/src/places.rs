//! Global places remain one sorted UTF-8 table. The local indexes are
//! private to this selection of languages and built on first use.
use crate::{
    Catalog, LanguageFiles, MalformedTable, Result, language_codes, language_files, lines,
    words::is_role,
};
use jiff::tz::{Offset, TimeZone};
use std::{
    collections::{BTreeMap, BTreeSet},
    sync::{Arc, OnceLock},
};
use unicode_normalization::{UnicodeNormalization, char::is_combining_mark};
use unitcast_parser::{NamedZone, ZoneNames, ZoneResolver};

/// Fallback when the caller does not have newer rules. No filesystem or
/// process-wide time-zone database is consulted.
#[derive(Clone, Copy, Default)]
pub struct BundledZones;
impl BundledZones {
    pub fn version() -> Option<&'static str> {
        Some(jiff_tzdb::VERSION)
    }

    pub fn available() -> impl Iterator<Item = &'static str> {
        jiff_tzdb::available()
    }
}
impl ZoneResolver for BundledZones {
    fn resolve(&self, id: &str) -> Option<TimeZone> {
        if let Some((name, bytes)) = jiff_tzdb::get(id) {
            return TimeZone::tzif(name, bytes).ok();
        }
        fixed_offset(id).map(TimeZone::fixed)
    }
}

fn fixed_offset(text: &str) -> Option<Offset> {
    let text = geography("offset-prefixes")
        .split_whitespace()
        .find_map(|prefix| {
            text.strip_prefix(prefix)
                .filter(|s| s.starts_with(['+', '-']))
        })
        .unwrap_or(text);
    let negative = text.starts_with('-');
    let rest = text.strip_prefix(['+', '-'])?;
    let mut fields = rest.split(':');
    let hours = fields.next()?.parse::<u8>().ok()?;
    let minutes = fields.next().unwrap_or("0").parse::<u8>().ok()?;
    let seconds = fields.next().unwrap_or("0").parse::<u8>().ok()?;
    if minutes >= 60 || seconds >= 60 || fields.next().is_some() {
        return None;
    }
    let magnitude = i32::from(hours)
        .checked_mul(3600)?
        .checked_add(i32::from(minutes).checked_mul(60)?)?
        .checked_add(seconds.into())?;
    Offset::from_seconds(if negative {
        magnitude.checked_neg()?
    } else {
        magnitude
    })
    .ok()
}

const PLACES: &str = include_str!("../../data/language/world-places.txt");
const MARKS: &[(char, char)] = include!(concat!(env!("OUT_DIR"), "/marks.rs"));
const GEO: &str = include_str!("../data/geography.txt");
const ZONES: &str = include_str!("../data/zones.txt");

fn geography(key: &str) -> &'static str {
    lines(GEO)
        .filter_map(|line| line.split_once(' '))
        .find(|(k, _)| *k == key)
        .map_or("", |(_, v)| v)
}

fn normalize_letters(name: &str) -> String {
    if name.is_ascii() {
        return name.to_ascii_lowercase();
    }
    let mut out = String::with_capacity(name.len());
    for c in name.nfd().flat_map(char::to_lowercase) {
        if (is_combining_mark(c) || matches!(c, '\u{200c}' | '\u{200d}'))
            && !MARKS.iter().any(|&(lo, hi)| (lo..=hi).contains(&c))
        {
            continue;
        }
        match c {
            'ß' => out.push_str("ss"),
            'æ' => out.push_str("ae"),
            'œ' => out.push_str("oe"),
            'ø' => out.push('o'),
            'ł' => out.push('l'),
            'đ' | 'ð' => out.push('d'),
            'þ' => out.push_str("th"),
            'ı' => out.push('i'),
            'ə' => out.push('a'),
            _ => out.push(c),
        }
    }
    out
}

pub fn place_key(name: &str) -> String {
    let latin = normalize_letters(name);
    if latin.chars().all(char::is_alphanumeric) && !GEO.contains(&latin) {
        return latin;
    }
    let mut chars = latin.chars().peekable();
    let mut plain = String::with_capacity(latin.len());
    while let Some(ch) = chars.next() {
        if ch == '.'
            || (matches!(ch, '\'' | '’' | '‘' | 'ʻ' | '`')
                && chars.peek().is_some_and(|n| n.is_alphabetic() || *n == '-'))
        {
            continue;
        }
        plain.push(ch);
    }
    // Removal of an apostrophe may leave a hyphen between letters.
    let mut result = String::with_capacity(plain.len());
    let mut chars = plain.chars().peekable();
    let mut previous_letter = false;
    while let Some(ch) = chars.next() {
        if previous_letter && (ch == '-' || ch == ',' || ch.is_whitespace()) {
            let mut rest = chars.clone();
            if ch != '-' {
                while rest.peek().is_some_and(|c| c.is_whitespace()) {
                    rest.next();
                }
                if ch != ',' && rest.peek() == Some(&',') {
                    rest.next();
                    while rest.peek().is_some_and(|c| c.is_whitespace()) {
                        rest.next();
                    }
                }
            }
            if rest.peek().is_some_and(|n| n.is_alphanumeric()) {
                result.push(' ');
                previous_letter = false;
                chars = rest;
                continue;
            }
        }
        previous_letter = ch.is_alphabetic();
        result.push(ch);
    }
    let text = result.trim();
    let mut out = String::with_capacity(text.len());
    for word in text.split(' ') {
        if !out.is_empty() {
            out.push(' ');
        }
        let replacement = lines(GEO)
            .filter_map(|l| l.strip_prefix("replace ")?.split_once(' '))
            .find(|(w, _)| *w == word);
        out.push_str(replacement.map_or(word, |(_, to)| to));
    }
    out
}

/// Reuse both forms across the worldwide index and all active languages.
struct Phrase<'a> {
    text: &'a str,
    lower: String,
    key: String,
}
impl<'a> Phrase<'a> {
    fn new(text: &'a str) -> Self {
        Self {
            text,
            lower: text.to_lowercase(),
            key: place_key(text),
        }
    }
}

#[derive(Clone, Copy)]
struct Place {
    name: &'static str,
    id: &'static str,
    region: &'static str,
    offered: bool,
}
// The place table is sorted by its first column. Keep only the offsets of
// its rows so that looking up ordinary non-place words never scans lines.
#[derive(Default)]
struct PlaceIndex(Box<[u32]>);

impl PlaceIndex {
    fn load() -> Result<Self> {
        let mut offset = 0usize;
        let mut rows = Vec::new();
        for line in PLACES.split_inclusive('\n') {
            if !line.starts_with('#') && line.contains('|') {
                rows.push(u32::try_from(offset).map_err(|_| MalformedTable)?);
            }
            offset = offset.saturating_add(line.len());
        }
        Ok(Self(rows.into_boxed_slice()))
    }
    fn starting_at(&self, key: &str) -> &'static str {
        let table = |start: &u32| PLACES.get(*start as usize..).unwrap_or_default();
        let i = self.0.partition_point(|start| {
            table(start)
                .split_once('|')
                .is_some_and(|(name, _)| name < key)
        });
        self.0.get(i).map_or("", table)
    }
    fn rows<'a>(&self, key: &'a str) -> impl Iterator<Item = Place> + use<'a> {
        self.starting_at(key).lines().map_while(move |line| {
            let mut fields = line.split('|');
            if fields.next()? != key {
                return None;
            }
            Some(Place {
                name: fields.next()?,
                id: fields.next()?,
                region: fields.next()?,
                offered: fields.next() == Some("+"),
            })
        })
    }
}

fn city(id: &str) -> Option<String> {
    let (region, _) = id.split_once('/')?;
    if !geography("regions")
        .split_ascii_whitespace()
        .any(|r| r == region)
    {
        return None;
    }
    let name = id.rsplit('/').next()?.replace('_', " ");
    (name != geography("exclude")).then_some(name)
}
fn same_zone(a: &str, b: &str) -> bool {
    a == b
        || jiff_tzdb::get(a)
            .zip(jiff_tzdb::get(b))
            .is_some_and(|((_, x), (_, y))| x == y)
}

#[derive(Default)]
struct World {
    index: PlaceIndex,
    by_phrase: BTreeMap<String, NamedZone>,
    by_id: BTreeMap<&'static str, NamedZone>,
    cities: BTreeMap<String, &'static str>,
    regions: BTreeMap<&'static str, Vec<&'static str>>,
    region_starts: BTreeSet<&'static str>,
    words: BTreeSet<&'static str>,
}

impl World {
    fn load() -> Result<Self> {
        let mut world = Self {
            index: PlaceIndex::load()?,
            ..Self::default()
        };
        for line in lines(ZONES) {
            let (id, names) = line.split_once('|').ok_or(MalformedTable)?;
            let name = names.split('|').next().ok_or(MalformedTable)?;
            let zone = NamedZone {
                source: None,
                id: id.into(),
                name: name.into(),
            };
            world.by_id.entry(id).or_insert_with(|| zone.clone());
            for alias in names.split('|') {
                world.by_phrase.insert(alias.to_lowercase(), zone.clone());
            }
        }
        for line in lines(include_str!("../../data/language/world-regions.txt")) {
            let (key, region) = line.split_once('|').ok_or(MalformedTable)?;
            world.regions.entry(key).or_default().push(region);
            world
                .region_starts
                .extend(key.match_indices(' ').filter_map(|(i, _)| key.get(..i)));
        }
        let default = language_files(language_codes().next().ok_or(MalformedTable)?)?;
        world.words.extend(
            default
                .entries()
                .filter(|e| is_role(e.key))
                .flat_map(|e| e.phrases()),
        );
        for id in jiff_tzdb::available() {
            if let Some(name) = city(id) {
                world.cities.entry(name.to_lowercase()).or_insert(id);
            }
        }
        Ok(world)
    }
    fn region(&self, key: &str, phrase: &str) -> Option<Place> {
        for (space, _) in key.rmatch_indices(' ') {
            let (begin, tail) = key.split_at_checked(space)?;
            let tail = tail.strip_prefix(' ')?;
            let Some(regions) = self.regions.get(tail) else {
                continue;
            };
            let cut = phrase
                .char_indices()
                .rev()
                .nth(tail.chars().count().saturating_sub(1))?
                .0;
            let (prefix, word) = phrase.split_at_checked(cut)?;
            if self.words.contains(word.to_lowercase().as_str())
                && word != word.to_uppercase()
                && !prefix.trim_end().ends_with(',')
            {
                continue;
            }
            if let Some(place) = self.index.rows(begin).find(|p| {
                regions.iter().any(|region| {
                    p.region == *region
                        || p.region
                            .strip_prefix(*region)
                            .is_some_and(|s| s.starts_with('-'))
                })
            }) {
                return Some(place);
            }
        }
        None
    }
    fn named(&self, place: Place) -> Option<NamedZone> {
        if let Some(known) = self.by_phrase.get(&place.name.to_lowercase()) {
            return Some(known.clone());
        }
        let (id, _) = jiff_tzdb::get(place.id)?;
        Some(NamedZone {
            source: None,
            id: id.into(),
            name: place.name.into(),
        })
    }
    fn places(&self, phrase: &Phrase<'_>) -> Vec<NamedZone> {
        let mut result = self
            .index
            .rows(&phrase.key)
            .enumerate()
            .filter(|(i, p)| *i == 0 || p.offered)
            .filter_map(|(_, p)| self.named(p))
            .collect::<Vec<_>>();
        if result.is_empty()
            && let Some(place) = self
                .region(&phrase.key, phrase.text)
                .and_then(|p| self.named(p))
        {
            result.push(place);
        }
        if result.len() < 2
            && let Some(curated) = self.by_phrase.get(&phrase.lower)
        {
            return vec![curated.clone()];
        }
        if result.is_empty()
            && let Some(id) = self.cities.get(&phrase.lower)
            && let Some(name) = city(id)
        {
            result.push(NamedZone {
                source: None,
                id: (*id).into(),
                name,
            });
        }
        result
    }
    fn meanings(&self, phrase: &Phrase<'_>) -> Vec<NamedZone> {
        let result = self.places(phrase);
        if result.is_empty()
            && let Some((id, _)) = jiff_tzdb::get(phrase.text)
        {
            return vec![self.name(id)];
        }
        result
    }
    fn name(&self, zone: &str) -> NamedZone {
        if let Some(known) = self.by_id.get(zone) {
            return known.clone();
        }
        let short = city(zone);
        let places = self.places(&Phrase::new(short.as_deref().unwrap_or(zone)));
        if let Some(first) = places.first()
            && same_zone(&first.id, zone)
        {
            let mut named = first.clone();
            if places.len() > 1
                && let Some(short) = short.clone()
            {
                named.name = short;
            }
            return named;
        }
        if let Some(known) = self.by_id.values().find(|z| same_zone(&z.id, zone)) {
            return known.clone();
        }
        // Old short identifiers may be used as a modern place abbreviation
        // with different rules. Print the equivalent IANA identifier instead.
        if short.is_none()
            && !places.is_empty()
            && let Some(id) = jiff_tzdb::available().find(|id| {
                id.contains('/')
                    && same_zone(id, zone)
                    && !self.by_phrase.contains_key(&id.to_lowercase())
            })
        {
            return NamedZone {
                source: None,
                id: id.into(),
                name: id.into(),
            };
        }
        if let Some(offset) = fixed_offset(zone) {
            let base = geography("universal");
            if offset == Offset::UTC {
                return NamedZone {
                    source: None,
                    id: base.into(),
                    name: base.into(),
                };
            }
            let seconds = offset.seconds().unsigned_abs();
            let sign = if offset.seconds() < 0 { '-' } else { '+' };
            return NamedZone {
                source: None,
                id: zone.into(),
                name: format!(
                    "{base}{sign}{:02}:{:02}",
                    seconds / 3600,
                    (seconds / 60) % 60
                ),
            };
        }
        NamedZone {
            source: None,
            id: zone.into(),
            name: zone.into(),
        }
    }
    fn beginning(&self, phrase: &Phrase<'_>, allow_region: bool) -> bool {
        let lower = format!("{} ", phrase.lower);
        let normalized = phrase.key.as_str();
        if normalized.rmatch_indices(' ').any(|(i, _)| {
            normalized.split_at_checked(i).is_some_and(|(city, area)| {
                self.region_starts.contains(area.trim_start())
                    && self.index.rows(city).next().is_some()
            })
        }) {
            return true;
        }
        let key = format!("{normalized} ");
        self.by_phrase
            .range(lower.clone()..)
            .next()
            .is_some_and(|(s, _)| s.starts_with(&lower))
            || self
                .cities
                .range(lower.clone()..)
                .next()
                .is_some_and(|(s, _)| s.starts_with(&lower))
            || {
                let row = self
                    .index
                    .starting_at(if allow_region { normalized } else { &key });
                row.starts_with(&key)
                    || allow_region
                        && row
                            .strip_prefix(normalized)
                            .is_some_and(|rest| rest.starts_with('|'))
            }
    }
}

#[derive(Default)]
struct Local {
    aliases: BTreeMap<String, &'static str>,
    shown: BTreeMap<&'static str, &'static str>,
    beginnings: BTreeSet<String>,
    endings: Vec<(String, String)>,
}
impl Local {
    fn load(files: &LanguageFiles) -> Self {
        let mut result = Self::default();
        let mut pairs = Vec::new();
        let mut rows = Vec::new();
        for (name, forms) in files.place_names() {
            if let Some(first) = forms.split('|').next() {
                result.shown.insert(name, first);
            }
            rows.push((name, forms));
        }
        for (name, forms) in rows.into_iter().rev() {
            pairs.extend(forms.split('|').map(|form| (form, name)));
        }
        for entry in files.entries() {
            for phrase in entry.phrases() {
                if entry.key == "place" {
                    result.shown.entry(entry.arg).or_insert(phrase);
                    pairs.push((phrase, entry.arg));
                } else if entry.key == "place-ending"
                    && let Some((written, usual)) = phrase.split_once('>')
                {
                    result.endings.push((place_key(written), place_key(usual)));
                }
            }
        }
        for (form, name) in &pairs {
            result.aliases.insert(place_key(form), name);
        }
        for (form, name) in pairs {
            result.aliases.insert(form.to_lowercase(), name);
        }
        for key in result.aliases.keys() {
            for (i, _) in key.match_indices(' ') {
                if let Some(start) = key.get(..i) {
                    result.beginnings.insert(start.to_owned());
                }
            }
        }
        result
    }
    fn forms<'a>(&'a self, word: &'a str) -> impl Iterator<Item = String> + 'a {
        std::iter::once(word.to_owned()).chain(self.endings.iter().filter_map(
            move |(ending, usual)| word.strip_suffix(ending).map(|s| format!("{s}{usual}")),
        ))
    }
    fn starts(&self, key: &str) -> Vec<String> {
        if key.is_empty() || self.beginnings.contains(key) {
            return vec![key.into()];
        }
        if self.endings.is_empty() {
            return vec![];
        }
        let mut candidates = vec![String::new()];
        for part in key.split(' ') {
            let mut next = Vec::new();
            let mut seen = BTreeSet::new();
            for prefix in candidates {
                for form in self.forms(part) {
                    let joined = if prefix.is_empty() {
                        form
                    } else {
                        format!("{prefix} {form}")
                    };
                    if self.beginnings.contains(&joined) && seen.insert(joined.clone()) {
                        next.push(joined);
                    }
                }
            }
            candidates = next;
            if candidates.is_empty() {
                break;
            }
        }
        candidates
    }
    fn canonical(&self, phrase: &Phrase<'_>) -> Option<&'static str> {
        if self.aliases.is_empty() {
            return None;
        }
        let key = phrase.key.as_str();
        if let Some(name) = self
            .aliases
            .get(&phrase.lower)
            .or_else(|| self.aliases.get(key))
        {
            return Some(name);
        }
        if self.endings.is_empty() {
            return None;
        }
        let (first, last) = key.rsplit_once(' ').unwrap_or(("", key));
        for prefix in self.starts(first) {
            for form in self.forms(last) {
                let joined = if prefix.is_empty() {
                    form
                } else {
                    format!("{prefix} {form}")
                };
                if let Some(name) = self.aliases.get(&joined) {
                    return Some(name);
                }
            }
        }
        None
    }
}

struct Translations {
    files: &'static LanguageFiles,
    data: OnceLock<Local>,
}
impl Translations {
    fn new(files: &'static LanguageFiles) -> Self {
        Self {
            files,
            data: OnceLock::new(),
        }
    }
    fn get(&self) -> &Local {
        self.data.get_or_init(|| Local::load(self.files))
    }
}

struct Zones {
    world: World,
    active: Vec<Arc<Translations>>,
    shown: Arc<Translations>,
}

impl Catalog {
    pub fn zones(&self, codes: &[String], shown: &str) -> Result<Arc<dyn ZoneNames>> {
        let active = codes
            .iter()
            .map(|code| language_files(code).map(|files| Arc::new(Translations::new(files))))
            .collect::<Result<Vec<_>>>()?;
        let shown = if let Some(found) = active.iter().find(|entry| entry.files.code == shown) {
            found.clone()
        } else {
            Arc::new(Translations::new(language_files(shown)?))
        };
        Ok(Arc::new(Zones {
            world: World::load()?,
            active,
            shown,
        }))
    }
}

impl ZoneNames for Zones {
    fn meanings_of(&self, phrase: &str, languages: &[String]) -> Vec<NamedZone> {
        let mut local = Vec::<NamedZone>::new();
        let phrase = Phrase::new(phrase);
        let world = self.world.meanings(&phrase);
        for code in languages {
            if let Some(entry) = self.active.iter().find(|t| t.files.code == code) {
                let name = entry.get().canonical(&phrase);
                let place = if let Some(name) = name {
                    self.world.meanings(&Phrase::new(name)).into_iter().next()
                } else if !entry.files.has_places() {
                    world.first().cloned()
                } else {
                    None
                };
                if let Some(place) = place
                    && !local.iter().any(|z| z.name == place.name)
                {
                    local.push(place);
                }
            }
        }
        for zone in world {
            if !local.iter().any(|z| z.name == zone.name) {
                local.push(zone);
            }
        }
        local
    }
    fn languages_of(&self, phrase: &str) -> Vec<String> {
        let phrase = Phrase::new(phrase);
        if !self.world.meanings(&phrase).is_empty() {
            return vec![];
        }
        self.active
            .iter()
            .filter(|t| t.get().canonical(&phrase).is_some())
            .map(|t| t.files.code.into())
            .collect()
    }
    fn name_of(&self, zone: &str) -> NamedZone {
        self.world.name(zone)
    }
    fn text_of(&self, name: &str) -> String {
        self.shown
            .get()
            .shown
            .get(name)
            .copied()
            .unwrap_or(name)
            .to_owned()
    }
    fn is_beginning(&self, phrase: &str) -> bool {
        self.prefix(phrase, false)
    }
    fn can_continue(&self, phrase: &str) -> bool {
        self.prefix(phrase, true)
    }
}

impl Zones {
    fn prefix(&self, text: &str, allow_region: bool) -> bool {
        if text.is_empty() {
            return false;
        }
        let phrase = Phrase::new(text);
        self.world.beginning(&phrase, allow_region)
            || self
                .active
                .iter()
                .any(|t| !t.get().starts(&phrase.key).is_empty())
    }
}

/// The universal reference for the extra time row.
pub fn universal_zone() -> &'static str {
    geography("universal")
}
