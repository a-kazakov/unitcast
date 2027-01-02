//! Expand the spelling priorities once, before any query. Ordered vectors
//! determine precedence. Sets only decide whether a form is already taken.
use crate::{
    Catalog, Error, Language, MalformedTable, Result, factors_of, list,
    names::{Name, before},
    units::Prefix,
};
use std::collections::BTreeSet;
use unicode_normalization::UnicodeNormalization;
use unitcast_number::{Fraction, One, decimal};
use unitcast_parser::{UnitReading, UnitSpelling};

fn placed(mark: &str) -> &str {
    mark.trim_start_matches(['&', '!', '~', '%', '+', '=', '-'])
}
pub(crate) fn form_text(mark: &str) -> &str {
    let text = placed(mark);
    let text = text.strip_prefix('$').unwrap_or(text);
    let text = text.strip_prefix('<').unwrap_or(text);
    text.split_once('@').map_or(text, |(word, _)| word)
}

fn variants(text: &str) -> impl Iterator<Item = String> + use<> {
    std::iter::once(text.to_owned()).chain(text.contains('-').then(|| text.replace('-', " ")))
}
fn reading(id: &str) -> UnitReading {
    UnitReading {
        factors: vec![(id.to_string(), 1)],
        count: Fraction::one(),
    }
}

fn compound(key: &str) -> Result<UnitReading> {
    let (count, unit) = if let Some((n, unit)) = key.split_once(' ') {
        (decimal(n).map_err(|_| MalformedTable)?, unit)
    } else {
        (Fraction::one(), key)
    };
    Ok(UnitReading {
        factors: factors_of(unit).ok_or(MalformedTable)?,
        count,
    })
}

struct Builder<'a> {
    language: &'a Language,
    catalog: &'a Catalog,
    items: Vec<UnitSpelling>,
    taken: BTreeSet<String>,
    latin: bool,
}

#[derive(Default, Clone, Copy)]
struct Flags {
    case: bool,
    rare: bool,
    name: bool,
}

impl Language {
    pub fn spellings(&self, catalog: &Catalog) -> Result<Vec<UnitSpelling>> {
        let mut builder = Builder {
            language: self,
            catalog,
            items: vec![],
            taken: BTreeSet::new(),
            latin: self.entries.iter().any(|entry| entry.key == "latin"),
        };
        let names = &self.names;
        for (key, forms) in &names.priorities {
            let meaning = compound(key)?;
            for mark in list(forms) {
                builder.form(mark, &meaning, mark.starts_with("!!"));
            }
        }
        for line in &names.units {
            for name in line.name.all() {
                for text in variants(name) {
                    let flags = Flags {
                        name: name == text,
                        ..Flags::default()
                    };
                    builder.add(text, line.id, flags, false);
                }
            }
            for (mark, borrowed) in &line.forms {
                let start = builder.items.len();
                builder.form(mark, &reading(line.id), true);
                if *borrowed {
                    for item in builder.items.iter_mut().skip(start) {
                        item.fallback = !builder.latin;
                        item.international_alias = !line
                            .international_symbol
                            .is_some_and(|s| s.all().any(|symbol| symbol == item.text));
                    }
                }
            }
        }
        // Single letters that people write in a sum such as `1w2d`.
        for (id, forms) in &names.aliases {
            for mark in list(forms).filter(|mark| mark.starts_with('-')) {
                builder.form(mark, &reading(id), true);
            }
        }
        for id in &catalog.currencies {
            builder.add(
                id.clone(),
                id,
                Flags {
                    name: true,
                    ..Flags::default()
                },
                false,
            );
            builder.form(&format!("<{id}"), &reading(id), true);
        }
        for (id, fields) in &names.currencies {
            builder.currency(id, fields);
        }
        for line in &names.units {
            for prefix in &catalog.unit(line.id).ok_or(Error::UnknownUnit)?.prefixes {
                builder.prefixed(line, prefix)?;
            }
        }
        for (id, forms) in &names.aliases {
            for mark in list(forms).filter(|mark| !mark.starts_with('-')) {
                builder.form(mark, &reading(id), true);
            }
        }
        let local = names
            .compounds
            .len()
            .saturating_sub(names.international_compounds);
        for (i, (key, forms)) in names.compounds.iter().enumerate() {
            for mark in list(forms) {
                let mark = mark.replace('=', "");
                let mut item = builder.spelling(form_text(&mark).into(), compound(key)?);
                item.international_alias = i >= local;
                item.fallback = item.international_alias && !builder.latin;
                item.case_sensitive = mark.starts_with(['!', '~', '%']);
                item.written_before = placed(&mark).starts_with(['$', '<']);
                item.written_after = !placed(&mark).starts_with('<');
                builder.items.push(item);
            }
        }
        // Reserve by meaning too. A homonym can hide a printed symbol
        // from the ordinary prefix expansion, or be valid only before a value.
        let known = builder
            .items
            .iter()
            .filter_map(|s| match s.reading.factors.as_slice() {
                [(id, 1)] if s.written_after => Some((s.text.as_str(), id.as_str())),
                _ => None,
            })
            .collect::<BTreeSet<_>>();
        let taken = builder
            .items
            .iter()
            .map(|item| item.text.as_str())
            .collect::<BTreeSet<_>>();
        let mut missing = vec![];
        for line in &names.units {
            let Some(forms) = line.symbol else {
                continue;
            };
            let unit = catalog.unit(line.id).ok_or(Error::UnknownUnit)?;
            for symbol in forms.all() {
                if !known.contains(&(symbol, line.id)) {
                    missing.push((
                        symbol.to_owned(),
                        line.id.to_owned(),
                        taken.contains(symbol),
                    ));
                }
                for prefix in &unit.prefixes {
                    let Some(prefix_name) = names.prefix(prefix.id) else {
                        continue;
                    };
                    if let Some(text) = line.prefixed_symbol(prefix_name, symbol) {
                        let id = format!("{}{}", prefix.id, line.id);
                        if !known.contains(&(text.as_str(), id.as_str())) {
                            missing.push((text, id, true));
                        }
                    }
                }
            }
        }
        for (text, id, rare) in missing {
            builder.add(
                text,
                &id,
                Flags {
                    case: true,
                    rare,
                    name: false,
                },
                false,
            );
        }
        for line in &names.units {
            for (mark, latin) in line.forms.iter().filter(|(s, _)| s.starts_with('%')) {
                for prefix in &catalog.unit(line.id).ok_or(Error::UnknownUnit)?.prefixes {
                    if let Some(symbol) = names.prefix(prefix.id).and_then(|p| p.borrowed) {
                        let start = builder.items.len();
                        builder.add(
                            format!("{symbol}{}", form_text(mark)),
                            &format!("{}{}", prefix.id, line.id),
                            Flags {
                                case: true,
                                rare: true,
                                name: false,
                            },
                            false,
                        );
                        if *latin
                            && !builder.latin
                            && let Some(item) = builder.items.get_mut(start)
                        {
                            item.fallback = true;
                        }
                    }
                }
            }
        }
        builder.lengths()?;
        crate::versions::expand(&mut builder.items, &names.qualifiers, catalog)?;
        // Do not revive a replaced name that a qualified spelling now covers.
        if !names.replaced.is_empty() {
            let known = builder
                .items
                .iter()
                .map(|s| s.text.to_lowercase())
                .chain(
                    self.entries
                        .iter()
                        .flat_map(|e| e.phrases())
                        .map(str::to_lowercase),
                )
                .collect::<BTreeSet<_>>();
            for line in &names.replaced {
                for text in line.name.all().flat_map(variants) {
                    if !known.contains(&text.to_lowercase()) && !text.chars().any(char::is_numeric)
                    {
                        builder.add(text, line.id, Flags::default(), false);
                    }
                }
            }
        }
        crate::versions::abbreviations(&mut builder.items, &names.qualifiers, catalog);
        // Expand after local names, international forms and set symbols are known.
        // A contextual spelling never supplies a standalone name or a prefix.
        let original = builder.items.len();
        for &(id, source) in &names.parts {
            let source = reading(source);
            let mut parts = Vec::new();
            for item in builder.items.iter().take(original) {
                if item.reading == source && !item.part {
                    let mut part = item.clone();
                    part.reading = reading(id);
                    part.part = true;
                    part.name = false;
                    part.unlikely = false;
                    part.exact_alternative = false;
                    parts.push(part);
                }
            }
            if parts.is_empty() || catalog.unit(id).is_none() {
                return Err(MalformedTable);
            }
            builder.items.extend(parts);
        }
        Ok(builder.items)
    }
}

impl Builder<'_> {
    fn spelling(&self, text: String, reading: UnitReading) -> UnitSpelling {
        let singular = self.language.names.singular(&text);
        UnitSpelling {
            text,
            reading,
            case_sensitive: false,
            written_before: false,
            written_after: true,
            regions: vec![],
            abbreviated: false,
            qualified: false,
            unlikely: false,
            exact_alternative: false,
            part: false,
            name: false,
            international_alias: false,
            fallback: false,
            language: Some(self.language.code.into()),
            singular,
        }
    }

    fn reserve(&mut self, text: &str) -> bool {
        self.taken.insert(if text.is_ascii() {
            text.to_owned()
        } else {
            text.nfkc().collect()
        })
    }

    fn add(&mut self, text: String, id: &str, flags: Flags, only_if_free: bool) {
        if !self.reserve(&text) && only_if_free {
            return;
        }
        let mut item = self.spelling(text, reading(id));
        item.case_sensitive = flags.case;
        item.unlikely = flags.rare;
        item.name = flags.name;
        self.items.push(item);
    }

    fn form(&mut self, mark: &str, reading: &UnitReading, reserve: bool) {
        let after = !placed(mark).starts_with('<');
        for text in variants(form_text(mark)) {
            if after && reserve {
                self.reserve(&text);
            }
            let mut item = self.spelling(text, reading.clone());
            item.case_sensitive = mark
                .trim_start_matches('&')
                .starts_with(['!', '~', '%', '-']);
            item.written_before = placed(mark).starts_with(['$', '<']);
            item.written_after = after;
            item.exact_alternative = mark.starts_with("!!");
            item.unlikely = item.exact_alternative || mark.starts_with('-');
            item.part = mark.starts_with('&');
            if let Some((_, region)) = mark.split_once('@') {
                item.regions.push(region.into());
            }
            self.items.push(item);
        }
    }
    fn currency(&mut self, id: &str, fields: &str) {
        let mut fields = fields.split('|');
        let meaning = reading(id);
        for sign in list(fields.next().unwrap_or_default()) {
            if sign.contains('<') {
                self.form(sign, &meaning, true);
            } else {
                let bare = sign.trim_start_matches('!');
                let marks = sign.strip_suffix(bare).unwrap_or_default();
                self.form(&format!("{marks}${bare}"), &meaning, true);
            }
        }
        let names = fields.next().unwrap_or_default();
        for name in list(names) {
            self.form(name, &meaning, true);
        }
        for country in list(fields.next().unwrap_or_default()) {
            for name in list(names) {
                self.form(&format!("{country} {name}"), &meaning, true);
            }
        }
    }
    fn prefixed(&mut self, line: &Name, prefix: &Prefix) -> Result<()> {
        let id = format!("{}{}", prefix.id, line.id);
        let names = &self.language.names;
        let written = names.prefix(prefix.id).ok_or(MalformedTable)?;
        for name in line.name.all() {
            for text in variants(name) {
                self.add(
                    before(written.word(), &text),
                    &id,
                    Flags {
                        name: name == text,
                        ..Flags::default()
                    },
                    true,
                );
            }
        }
        let aliases = names
            .aliases
            .iter()
            .filter(|(key, _)| *key == line.id)
            .flat_map(|(_, forms)| list(forms));
        let forms = line
            .forms
            .iter()
            .map(|(s, _)| *s)
            .chain(aliases)
            .filter(|s| s.starts_with('+'))
            .flat_map(|s| variants(form_text(s)))
            .collect::<Vec<_>>();
        for word in &written.words {
            if *word != written.word() {
                for name in line.name.all() {
                    self.add(before(word, name), &id, Flags::default(), true);
                }
            }
            for form in &forms {
                self.add(before(word, form), &id, Flags::default(), true);
            }
        }
        for (form, latin) in line.forms.iter().filter(|(s, _)| s.starts_with(['~', '%'])) {
            let symbols = if *latin {
                &written.latin_symbols
            } else {
                &written.symbols
            };
            for symbol in symbols {
                let start = self.items.len();
                self.add(
                    format!("{symbol}{}", form_text(form)),
                    &id,
                    Flags {
                        case: true,
                        rare: prefix.unlikely,
                        name: false,
                    },
                    true,
                );
                if *latin
                    && !self.latin
                    && let Some(item) = self.items.get_mut(start)
                {
                    item.fallback = true;
                }
            }
        }
        Ok(())
    }
    fn lengths(&mut self) -> Result<()> {
        for item in std::mem::take(&mut self.items) {
            let mut open = None;
            for (i, (id, _)) in item.reading.factors.iter().enumerate() {
                if self
                    .catalog
                    .unit(id)
                    .ok_or(Error::UnknownUnit)?
                    .length
                    .is_some()
                {
                    open = Some((i, id));
                    break;
                }
            }
            if let Some((i, id)) = open {
                for unit in self.catalog.variants(id) {
                    let mut variant = item.clone();
                    variant.name = false;
                    variant
                        .reading
                        .factors
                        .get_mut(i)
                        .ok_or(MalformedTable)?
                        .0
                        .clone_from(&unit.id);
                    self.items.push(variant);
                }
            } else {
                self.items.push(item);
            }
        }
        for unit in &self.catalog.units {
            if let Some(text) = self.language.lengths.get(&unit.id) {
                let flags = Flags {
                    name: true,
                    ..Flags::default()
                };
                self.add(text.clone(), &unit.id, flags, true);
                for name in self.language.names_of(&unit.id) {
                    self.add(format!("{name} ({text})"), &unit.id, flags, true);
                }
            }
        }
        Ok(())
    }
}
