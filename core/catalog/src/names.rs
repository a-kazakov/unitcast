use crate::{
    Catalog, Error, LanguageFiles, MalformedTable, Result, UnitSet, language_codes, language_files,
    lines, list,
    plural::{Forms, Rules},
    words::Entry,
};
use std::{
    collections::{BTreeMap, BTreeSet},
    ops::Mul,
};
use unitcast_number::{finite_decimal, integer, significant};
use unitcast_parser::{PrintedWords, Singular, UnitPlace};

pub(crate) const LATIN: &str = include_str!("../../data/language/common/latin.txt");

#[derive(Default, Clone)]
pub struct SetStyle {
    pub symbols: BTreeMap<String, String>,
    pub joined: bool,
}

#[derive(Clone)]
pub(crate) struct Name {
    pub id: &'static str,
    pub name: Forms,
    pub symbol: Option<Forms>,
    pub international_symbol: Option<Forms>,
    pub forms: Vec<(&'static str, bool)>,
    latin_symbol: bool,
}

impl Name {
    fn parse(line: &'static str) -> Result<Self> {
        let mut parts = line.split('|');
        Ok(Self {
            id: parts.next().ok_or(MalformedTable)?,
            name: Forms(parts.next().ok_or(MalformedTable)?),
            symbol: parts.next().filter(|s| !s.is_empty()).map(Forms),
            international_symbol: None,
            forms: list(parts.next().ok_or(MalformedTable)?)
                .map(|s| (s, false))
                .collect(),
            latin_symbol: false,
        })
    }
}

#[derive(Clone)]
pub(crate) struct PrefixName {
    id: &'static str,
    pub words: Vec<&'static str>,
    pub latin_symbols: Vec<&'static str>,
    pub symbols: Vec<&'static str>,
    pub borrowed: Option<&'static str>,
}
impl PrefixName {
    fn parse(row: &'static str, latin: Option<&PrefixName>) -> Result<Self> {
        let mut parts = row.split('|');
        let id = parts.next().ok_or(MalformedTable)?;
        let words = list(parts.next().ok_or(MalformedTable)?).collect::<Vec<_>>();
        let mut symbols = list(parts.next().ok_or(MalformedTable)?).collect::<Vec<_>>();
        let latin_symbols = latin.map_or_else(|| symbols.clone(), |p| p.symbols.clone());
        if symbols.is_empty() {
            symbols.clone_from(&latin_symbols);
        }
        let borrowed = latin.and_then(|p| p.borrowed).or_else(|| parts.next());
        Ok(Self {
            id,
            words,
            latin_symbols,
            symbols,
            borrowed,
        })
    }
    pub fn word(&self) -> &'static str {
        self.words.first().copied().unwrap_or_default()
    }
}

pub(crate) fn before(prefix: &str, name: &str) -> String {
    let mut chars = name.chars();
    if prefix.starts_with(char::is_uppercase)
        && let Some(first) = chars.next()
    {
        return format!("{prefix}{}{}", first.to_lowercase(), chars.as_str());
    }
    format!("{prefix}{name}")
}

#[derive(Clone, Default)]
pub(crate) struct Names {
    pub units: Vec<Name>,
    pub replaced: Vec<Name>,
    index: BTreeMap<&'static str, usize>,
    pub prefixes: Vec<PrefixName>,
    pub sets: Vec<(&'static str, SetStyle)>,
    pub parts: Vec<(&'static str, &'static str)>,
    pub aliases: Vec<(&'static str, &'static str)>,
    pub priorities: Vec<(&'static str, &'static str)>,
    pub compounds: Vec<(&'static str, &'static str)>,
    pub international_compounds: usize,
    pub currencies: Vec<(&'static str, &'static str)>,
    pub singulars: BTreeMap<&'static str, Singular>,
}
impl Names {
    fn parse(rows: impl Iterator<Item = &'static str>, latin: Option<&Self>) -> Result<Self> {
        let mut table = Self::default();
        let mut names = vec![];
        for row in rows {
            let Some(mark) = row.chars().next() else {
                continue;
            };
            if !"+*>&^=?".contains(mark) {
                names.push(Name::parse(row)?);
                continue;
            }
            let body = row.trim_start_matches(mark);
            let (id, fields) = body.split_once('|').unwrap_or((body, ""));
            match mark {
                '+' => match fields.strip_prefix("&:") {
                    Some(source) => table.parts.push((id, source)),
                    None => table.aliases.push((id, fields)),
                },
                '*' => table.priorities.push((id, fields)),
                '>' => table.compounds.push((id, fields)),
                '=' => table.currencies.push((id, fields)),
                '^' => {
                    if table.prefix(id).is_none() {
                        table
                            .prefixes
                            .push(PrefixName::parse(body, latin.and_then(|l| l.prefix(id)))?);
                    }
                }
                '&' => {
                    let mut symbols = BTreeMap::new();
                    for entry in list(id) {
                        let Some((key, symbol)) = entry.split_once(':') else {
                            continue;
                        };
                        if key.is_empty() || symbol.is_empty() || symbol.contains(':') {
                            return Err(MalformedTable);
                        }
                        symbols.insert(key.to_owned(), symbol.to_owned());
                    }
                    table.sets.push((
                        id,
                        SetStyle {
                            symbols,
                            joined: fields == "joined",
                        },
                    ));
                }
                '?' => {
                    let (kind, forms) = fields
                        .split_once('|')
                        .map_or((Singular::Asked, fields), |(_, s)| (Singular::Whole, s));
                    table.singulars.extend(list(forms).map(|s| (s, kind)));
                }
                _ => return Err(MalformedTable),
            }
        }
        // Keep the first row for a unit and the position of its last row.
        let mut selected = BTreeMap::new();
        let mut order = vec![];
        for name in names.into_iter().rev() {
            let id = name.id;
            if let Some(old) = selected.insert(id, name) {
                table.replaced.push(old);
            } else {
                order.push(id);
            }
        }
        table.replaced.reverse();
        for key in order.into_iter().rev() {
            table.index.insert(key, table.units.len());
            table
                .units
                .push(selected.remove(key).ok_or(MalformedTable)?);
        }
        Ok(table)
    }
    pub fn prefix(&self, id: &str) -> Option<&PrefixName> {
        self.prefixes.iter().find(|p| p.id == id)
    }
    pub fn unit(&self, id: &str) -> Option<&Name> {
        self.units.get(*self.index.get(id)?)
    }
    fn with_fallback(&mut self, defaults: Names, latin: &Names) {
        let mut units = Vec::new();
        for default in defaults.units {
            let id = default.id;
            let mut name = self.unit(id).cloned().unwrap_or(Name {
                id,
                name: default.name,
                symbol: None,
                international_symbol: None,
                forms: vec![],
                latin_symbol: true,
            });
            if let Some(intl) = latin.unit(id) {
                // Local symbols still print first. International aliases and
                // their Latin prefixes are valid input in every script.
                name.forms
                    .extend(intl.forms.iter().map(|(mark, _)| (*mark, true)));
                name.latin_symbol =
                    name.symbol.is_none() || name.symbol.map(|s| s.0) == intl.symbol.map(|s| s.0);
                name.symbol = name.symbol.or(intl.symbol);
                name.international_symbol = intl.symbol;
            }
            units.push(name);
        }
        units.extend(
            self.units
                .drain(..)
                .rev()
                .filter(|n| !defaults.index.contains_key(n.id)),
        );
        self.units = units;
        self.index = self
            .units
            .iter()
            .enumerate()
            .map(|(i, n)| (n.id, i))
            .collect();
        self.international_compounds = latin.compounds.len();
        self.compounds.extend_from_slice(&latin.compounds);
    }
    pub fn singular(&self, text: &str) -> Option<Singular> {
        if self.singulars.is_empty() {
            return None;
        }
        let lower = text.to_lowercase();
        let mut words = lower.split(' ');
        let first = words.next()?;
        self.singulars
            .get(first)
            .or_else(|| {
                let last = words.next()?;
                if words.next().is_none() {
                    self.singulars.get(last)
                } else {
                    None
                }
            })
            .copied()
    }
}

/// Only output data is retained here. Factors and rates cannot be reached via
/// the parser's PrintedWords interface.
#[derive(Clone)]
pub struct Language {
    pub code: &'static str,
    pub plain_names: BTreeMap<String, String>,
    pub(crate) names: Names,
    pub(crate) entries: Vec<Entry>,
    usual: BTreeMap<String, String>,
    pub(crate) lengths: BTreeMap<String, String>,
    rules: Rules,
}

impl Catalog {
    pub fn language(&self, code: &str) -> Result<Language> {
        Language::new(self, language_files(code)?)
    }
}

impl Language {
    pub(crate) fn new(catalog: &Catalog, files: &LanguageFiles) -> Result<Self> {
        let entries = files.entries().collect::<Vec<_>>();
        let default = language_files(language_codes().next().ok_or(MalformedTable)?)?;
        let fallback = files.code != default.code;
        let latin = if fallback {
            Some(Names::parse(lines(LATIN), None)?)
        } else {
            None
        };
        let rows = lines(include_str!("../../data/language/common/units.txt"))
            .chain(lines(files.names))
            .chain(lines(files.units));
        let mut names = Names::parse(rows, latin.as_ref())?;
        let mut plain_names = BTreeMap::new();
        if let Some(latin) = latin {
            names.with_fallback(Names::parse(lines(default.names), None)?, &latin);
            for line in Names::parse(lines(files.units), None)?.units {
                plain_names.insert(line.id.into(), line.name.usual().into());
            }
        } else {
            for line in &names.units {
                let plain = line.forms.first().map_or(line.name.usual(), |(mark, _)| {
                    crate::spellings::form_text(mark)
                });
                plain_names.insert(line.id.into(), plain.into());
            }
        }
        let mut ids = BTreeSet::new();
        for name in &names.units {
            if catalog.unit(name.id).is_none() {
                return Err(Error::UnknownUnit);
            }
            if !ids.insert(name.id) {
                return Err(MalformedTable);
            }
        }
        let rules = Rules::parse(&entries)?;
        let usual = catalog
            .units
            .iter()
            .filter_map(|u| Some((u.id.clone(), u.usual.clone()?)))
            .collect();
        let mut language = Self {
            code: files.code,
            plain_names,
            names,
            entries,
            usual,
            lengths: BTreeMap::new(),
            rules,
        };
        for unit in &catalog.units {
            if let Some(length) = &unit.length {
                let n =
                    finite_decimal(&length.days.clone().mul(integer(i64::from(length.divisor))))
                        .ok_or(MalformedTable)?;
                let divisor = if length.divisor == 1 {
                    String::new()
                } else {
                    format!("/{}", length.divisor)
                };
                let rounded = significant(&length.days, 10);
                let day = language.name_of(&catalog.day, UnitPlace::After(Some(&rounded)));
                language
                    .lengths
                    .insert(unit.id.clone(), format!("{n}{divisor} {day}"));
            }
        }
        Ok(language)
    }
    fn parts<'a>(&'a self, id: &'a str) -> (Option<&'a PrefixName>, &'a str) {
        let base = self.usual.get(id).map_or(id, String::as_str);
        if self.names.unit(base).is_none() {
            for prefix in &self.names.prefixes {
                if let Some(tail) = base.strip_prefix(prefix.id)
                    && self.names.unit(tail).is_some()
                {
                    return (Some(prefix), tail);
                }
            }
        }
        (None, base)
    }
    pub(crate) fn names_of(&self, id: &str) -> Vec<String> {
        let (prefix, base) = self.parts(id);
        let Some(line) = self.names.unit(base) else {
            return vec![];
        };
        line.name
            .all()
            .map(|s| before(prefix.map_or("", PrefixName::word), s))
            .collect()
    }
    pub fn symbol_of(&self, id: &str, place: UnitPlace<'_>) -> String {
        let (prefix, base) = self.parts(id);
        if let Some(line) = self.names.unit(base)
            && let Some(forms) = line.symbol
        {
            let symbol = forms.at(place, &self.rules);
            if let Some(prefix) = prefix {
                if line.forms.iter().any(|(s, _)| {
                    s.starts_with(['~', '%']) && crate::spellings::form_text(s) == symbol
                }) {
                    let symbols = if line.latin_symbol {
                        &prefix.latin_symbols
                    } else {
                        &prefix.symbols
                    };
                    return format!("{}{symbol}", symbols.first().copied().unwrap_or_default());
                }
            } else {
                return symbol.into();
            }
        }
        self.name_of(id, place)
    }
    pub fn shown_as(&self, key: &str) -> Option<&str> {
        self.names
            .compounds
            .iter()
            .filter(|(k, _)| *k == key)
            .find_map(|(_, forms)| list(forms).find(|s| s.contains('=')))
            .map(|s| crate::spellings::form_text(s.trim_start_matches('=')))
    }
    pub fn style_of(&self, set: &UnitSet) -> SetStyle {
        self.names
            .sets
            .iter()
            .find(|(units, _)| {
                list(units)
                    .map(|s| s.split_once(':').map_or(s, |(id, _)| id))
                    .eq(set.units.iter().map(String::as_str))
            })
            .map(|(_, s)| s.clone())
            .unwrap_or_default()
    }
    fn text(&self, key: &str, arg: &str) -> &'static str {
        self.entries
            .iter()
            .find(|e| e.key == key && e.arg == arg)
            .map_or("", |e| e.text)
    }
    fn phrase(&self, key: &str, arg: &str) -> &'static str {
        list(self.text(key, arg)).next().unwrap_or("")
    }
    pub fn name_weekday(&self, date: &str, weekday: i32) -> String {
        self.text("day", "")
            .replace("{date}", date)
            .replace("{weekday}", self.phrase("weekday", &weekday.to_string()))
    }
    pub fn today(&self) -> &str {
        self.phrase("from-today", "0")
    }
    pub fn ahead(&self, unit: &str, number: &str, place: UnitPlace<'_>) -> String {
        Forms(self.text("ahead", unit))
            .at(place, &self.rules)
            .replace("{0}", number)
    }
    pub fn passed(&self, unit: &str, number: &str, place: UnitPlace<'_>) -> String {
        Forms(self.text("passed", unit))
            .at(place, &self.rules)
            .replace("{0}", number)
    }
}

impl PrintedWords for Language {
    fn name_of(&self, id: &str, place: UnitPlace<'_>) -> String {
        let (prefix, base) = self.parts(id);
        let name = self
            .names
            .unit(base)
            .map_or(base, |line| line.name.at(place, &self.rules));
        before(prefix.map_or("", PrefixName::word), name)
    }
    fn text_of(&self, id: &str, place: UnitPlace<'_>) -> String {
        let (count, id) = id
            .split_once(' ')
            .map_or((None, id), |(n, rest)| (n.parse::<i64>().ok(), rest));
        let mut text = if let Some(n) = count {
            format!(
                "{n} {}",
                self.name_of(id, UnitPlace::After(Some(&integer(n))))
            )
        } else {
            self.name_of(id, place)
        };
        if let Some(length) = self.lengths.get(id) {
            text.push_str(&format!(" ({length})"));
        }
        text
    }
    fn length_of(&self, id: &str) -> Option<String> {
        self.lengths.get(id).cloned()
    }
    fn date(&self, year: i32, month: i32, day: i32) -> String {
        let n = month.to_string();
        self.text("date", "")
            .replace("{day}", &day.to_string())
            .replace("{month}", self.phrase("month", &n))
            .replace("{number}", &n)
            .replace("{year}", &format!("{year:04}"))
    }
    fn time(&self, digits: &str, before_noon: bool) -> String {
        let half = self.phrase(
            if before_noon {
                "before-noon"
            } else {
                "after-noon"
            },
            "",
        );
        self.text("time", "")
            .replace("{time}", digits)
            .replace("{half}", half)
    }
    fn moment(&self, date: &str, time: &str) -> String {
        self.text("moment", "")
            .replace("{date}", date)
            .replace("{time}", time)
    }
    fn percent(&self) -> &str {
        self.entries
            .iter()
            .rev()
            .find(|e| e.key == "percent")
            .and_then(|e| e.phrases().next())
            .unwrap_or("")
    }
    fn timestamp(&self) -> &str {
        self.phrase("unix", "")
    }
    fn roman_format(&self) -> Option<&str> {
        self.entries
            .iter()
            .find(|e| e.key == "roman")
            .and_then(|e| e.phrases().next())
    }
    fn rational_format(&self) -> Option<&str> {
        self.entries
            .iter()
            .find(|e| e.key == "fraction")
            .and_then(|e| e.phrases().next())
    }
    fn number_base(&self) -> &str {
        self.phrase("base", "")
    }
}

#[cfg(test)]
mod tests {
    use super::Names;

    #[test]
    fn a_combined_symbol_has_exactly_one_key() {
        assert!(Names::parse(["&first:first:local"].into_iter(), None).is_err());
    }
}
