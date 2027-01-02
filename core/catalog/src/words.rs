use crate::{Catalog, Error, Language, MalformedTable, Result, lines, list, role};
use std::collections::{BTreeMap, BTreeSet};
use unitcast_number::{Constant, Function, decimal, integer};
use unitcast_parser::{
    ConstantName, DateOrder, FunctionName, LanguageWords, LocaleData, NumberSuffix, NumberSyntax,
    NumberWord, NumberWordKind, Operator, OperatorWord, ParserData, PowerWord, RoleWord,
};

pub struct LanguageFiles {
    pub code: &'static str,
    pub calendar: &'static str,
    pub words: &'static str,
    pub names: &'static str,
    pub units: &'static str,
    place_offsets: &'static [u16],
    place_forms: &'static str,
}

// Keep one copy of the embedded data across code generation units.
#[inline(never)]
fn tables() -> &'static [LanguageFiles] {
    include!(concat!(env!("OUT_DIR"), "/files.rs"))
}

pub fn language_codes() -> impl Iterator<Item = &'static str> {
    tables().iter().map(|f| f.code)
}
/// Return the supported primary language for a BCP 47 tag, including legacy aliases.
pub fn language_code(tag: &str) -> Option<&'static str> {
    let alias = tag.split('-').next()?;
    lines(include_str!("../../data/language/languages.txt"))
        .find(|line| {
            line.split_ascii_whitespace()
                .any(|name| name.eq_ignore_ascii_case(alias))
        })?
        .split_ascii_whitespace()
        .next()
}
pub fn language_files(code: &str) -> Result<&'static LanguageFiles> {
    tables()
        .iter()
        .find(|f| f.code == code)
        .ok_or(Error::UnknownLanguage)
}
pub fn locale_of(code: &str) -> Result<LocaleData> {
    let locale = language_files(code)?
        .entries()
        .find(|e| e.key == "locale")
        .ok_or(MalformedTable)?;
    let mut parts = locale.text.split_ascii_whitespace();
    let region = parts.next().ok_or(MalformedTable)?.to_owned();
    let decimal_separator = parts
        .next()
        .and_then(|s| s.chars().next())
        .ok_or(MalformedTable)?;
    let group_separator = parts
        .next()
        .and_then(|s| s.chars().next())
        .map(|ch| if ch == '_' { '\u{a0}' } else { ch });
    let date_order = match parts.next() {
        Some("month") => DateOrder::MonthFirst,
        Some("day") => DateOrder::DayFirst,
        _ => DateOrder::YearFirst,
    };
    Ok(LocaleData {
        region,
        decimal_separator,
        group_separator,
        date_order,
        hour24: parts.next() == Some("24"),
        pairs: parts.next() == Some("pairs"),
    })
}

#[derive(Clone, Copy)]
pub(crate) struct Entry {
    pub key: &'static str,
    pub arg: &'static str,
    pub text: &'static str,
}
impl Entry {
    pub fn phrases(&self) -> impl Iterator<Item = &'static str> + use<> {
        list(self.text).filter(|p| *p != "-")
    }
}
impl LanguageFiles {
    pub fn place_names(&self) -> impl Iterator<Item = (&'static str, &'static str)> {
        const KEYS: &str = include_str!(concat!(env!("OUT_DIR"), "/place-keys.txt"));
        self.place_offsets
            .iter()
            .zip(self.place_forms.lines())
            .filter_map(|(&offset, forms)| {
                let name = KEYS.get(usize::from(offset)..)?.lines().next()?;
                Some((name, forms))
            })
    }

    pub(crate) fn has_places(&self) -> bool {
        !self.place_offsets.is_empty()
    }

    pub(crate) fn entries(&self) -> impl Iterator<Item = Entry> + use<> {
        lines(self.calendar)
            .chain(lines(self.words))
            .chain(lines(include_str!("../../data/language/common/words.txt")))
            .filter_map(|line| line.split_once(':'))
            .map(|(name, text)| {
                let (key, arg) = name.split_once(' ').unwrap_or((name, ""));
                Entry {
                    key,
                    arg,
                    text: text.trim(),
                }
            })
    }
}

#[derive(Default)]
struct Shared {
    functions: Vec<FunctionName>,
    constants: Vec<ConstantName>,
    number_syntax: NumberSyntax,
    ignored_endings: Vec<String>,
}

impl Shared {
    fn load() -> Result<Self> {
        let mut data = Self::default();
        for row in lines(include_str!("../data/math.txt")) {
            let (meta, names) = row.split_once('|').ok_or(MalformedTable)?;
            let mut parts = meta.split_ascii_whitespace();
            let key = parts.next().ok_or(MalformedTable)?;
            if let Some(name) = key.strip_prefix('=') {
                let constant = name.parse::<Constant>().map_err(|_| MalformedTable)?;
                let circular = parts.next() == Some("circular");
                data.constants
                    .extend(list(names).map(|phrase| ConstantName {
                        phrase: phrase.into(),
                        constant,
                        circular,
                    }));
            } else {
                let function = key.parse::<Function>().map_err(|_| MalformedTable)?;
                let last_argument = parts
                    .next()
                    .map(decimal)
                    .transpose()
                    .map_err(|_| MalformedTable)?;
                let indexed = parts.next() == Some("indexed");
                data.functions
                    .extend(list(names).map(|phrase| FunctionName {
                        phrase: phrase.into(),
                        function,
                        last_argument: last_argument.clone(),
                        indexed,
                        after: false,
                    }));
            }
        }
        for row in lines(include_str!("../data/notation.txt")) {
            let mut parts = row.split_ascii_whitespace();
            match parts.next() {
                Some("exponents") => data
                    .number_syntax
                    .exponent_marks
                    .extend(parts.flat_map(str::chars)),
                Some("ignored") => data.ignored_endings.extend(parts.map(str::to_owned)),
                Some("radix") => {
                    let letter = parts
                        .next()
                        .and_then(|s| s.chars().next())
                        .ok_or(MalformedTable)?;
                    let base = parts
                        .next()
                        .and_then(|s| s.parse().ok())
                        .ok_or(MalformedTable)?;
                    data.number_syntax.radix_prefixes.insert(letter, base);
                }
                _ => return Err(MalformedTable),
            }
        }
        Ok(data)
    }
}

fn operator(key: &str) -> Option<Operator> {
    Some(match key {
        "plus" => Operator::Add,
        "minus" => Operator::Subtract,
        "times" => Operator::Multiply,
        "divided-by" => Operator::Divide,
        "to-the-power-of" => Operator::Power,
        _ => return None,
    })
}
pub(crate) fn is_role(key: &str) -> bool {
    operator(key).is_none()
        && !matches!(
            key,
            "function"
                | "function-after"
                | "exponent-after"
                | "exponent-before"
                | "number"
                | "myriad"
                | "dozen"
                | "part"
                | "letters"
                | "letters-alone"
                | "month"
                | "weekday"
                | "locale"
                | "latin"
                | "plural"
                | "date"
                | "day"
                | "time"
                | "moment"
                | "ahead"
                | "passed"
                | "place"
                | "place-ending"
        )
}

// Replace whole names, including multiword ones, longest first. Combining
// marks belong to the preceding letter even in decomposed text.
fn with_sign(text: &str, names: &[&str]) -> String {
    let letter = |c: char| c.is_alphabetic() || unicode_normalization::char::is_combining_mark(c);
    let mut rest = text;
    let mut inside = false;
    let mut out = String::new();
    while let Some(ch) = rest.chars().next() {
        if !inside
            && let Some(tail) = names
                .iter()
                .filter_map(|name| rest.strip_prefix(*name))
                .find(|tail| !tail.starts_with(letter))
        {
            out.push('%');
            rest = tail;
        } else {
            inside = letter(ch);
            out.push(ch);
            rest = rest.get(ch.len_utf8()..).unwrap_or_default();
        }
    }
    out
}

fn percent_questions(roles: &mut Vec<RoleWord>) {
    let mut names = roles
        .iter()
        .filter(|w| w.role == "percent" && !w.phrase.is_empty() && !w.phrase.contains('%'))
        .map(|w| w.phrase.as_str())
        .collect::<Vec<_>>();
    names.sort_by_key(|n| std::cmp::Reverse(n.len()));
    let mut extra = Vec::new();
    for key in ["share", "share-of", "share-after", "percent-change"] {
        let questions = roles.iter().filter(|w| w.role == key);
        let mut seen = questions
            .clone()
            .map(|w| w.phrase.clone())
            .collect::<BTreeSet<_>>();
        for question in questions {
            let sign = with_sign(&question.phrase, &names);
            if sign.contains('%') {
                for phrase in [
                    sign.clone(),
                    sign.replace(" %", "%"),
                    sign.replace("% ", "%"),
                ] {
                    if seen.insert(phrase.clone()) {
                        extra.push(RoleWord {
                            phrase,
                            role: key.into(),
                            value: None,
                            case_sensitive: false,
                        });
                    }
                }
            }
        }
    }
    roles.extend(extra);
}

fn number(entry: &Entry, text: &str) -> Result<NumberWord> {
    let value = if entry.key == "dozen" {
        integer(12)
    } else {
        decimal(entry.arg).map_err(|_| MalformedTable)?
    };
    let kind = match entry.key {
        "myriad" => NumberWordKind::Myriad,
        "dozen" => NumberWordKind::Dozen,
        "part" => NumberWordKind::Fraction,
        _ if !value.is_integer() => NumberWordKind::Unit,
        _ => match entry.arg.parse::<i64>().unwrap_or(i64::MAX) {
            1000.. => NumberWordKind::Scale,
            101.. => NumberWordKind::Hundreds,
            100 => NumberWordKind::Hundred,
            n if n >= 20 && n.rem_euclid(10) == 0 => NumberWordKind::Ten,
            _ => NumberWordKind::Unit,
        },
    };
    Ok(NumberWord {
        text: text.into(),
        value,
        kind,
    })
}

impl LanguageFiles {
    fn grammar(&self, shared: &Shared) -> Result<LanguageWords> {
        let mut words = LanguageWords {
            code: self.code.into(),
            ..Default::default()
        };
        let entries = self.entries().collect::<Vec<_>>();
        let mut seen = BTreeSet::new();
        // Group by key, retaining the order of its first appearance.
        for key in entries.iter().map(|e| e.key).filter(|k| seen.insert(*k)) {
            for entry in entries.iter().filter(|e| e.key == key) {
                let value = entry.arg.parse::<i32>().ok();
                for text in entry.phrases() {
                    if let Some(operator) = operator(key) {
                        words.operators.push(OperatorWord {
                            phrase: text.into(),
                            operator,
                        });
                    } else if is_role(key) {
                        let phrase = text.trim_start_matches('!');
                        words.roles.push(RoleWord {
                            phrase: phrase.to_owned(),
                            role: key.into(),
                            value,
                            case_sensitive: phrase != text
                                || matches!(key, "iso-separator" | "iso-utc"),
                        });
                    } else {
                        match key {
                            "month" | "weekday" => {
                                let numbers = if key == "month" {
                                    &mut words.calendar.months
                                } else {
                                    &mut words.calendar.weekdays
                                };
                                let value = value.ok_or(MalformedTable)?;
                                numbers.insert(text.to_lowercase(), value);
                                if key == "month" {
                                    let names = &mut words.calendar.month_names;
                                    names.entry(value).or_insert_with(|| text.to_owned());
                                }
                            }
                            "function" | "function-after" => {
                                let known = shared
                                    .functions
                                    .iter()
                                    .find(|f| f.phrase == entry.arg)
                                    .ok_or(MalformedTable)?;
                                words.functions.push(FunctionName {
                                    phrase: text.into(),
                                    function: known.function,
                                    last_argument: known.last_argument.clone(),
                                    indexed: false,
                                    after: key == "function-after",
                                });
                            }
                            "exponent-after" | "exponent-before" => {
                                let powers = if key == "exponent-after" {
                                    &mut words.power_suffixes
                                } else {
                                    &mut words.power_prefixes
                                };
                                powers.push(PowerWord {
                                    phrase: text.into(),
                                    exponent: value.ok_or(MalformedTable)?,
                                });
                            }
                            "number" | "myriad" | "dozen" | "part" => {
                                words.number_words.push(number(entry, text)?)
                            }
                            "letters" | "letters-alone" => {
                                let power = value
                                    .filter(|n| n.unsigned_abs() <= 100)
                                    .ok_or(MalformedTable)?;
                                words.number_suffixes.push(NumberSuffix {
                                    text: text.into(),
                                    factor: integer(10).pow(power),
                                    stands_alone: key == "letters-alone",
                                });
                            }
                            _ => {}
                        }
                    }
                }
            }
        }
        percent_questions(&mut words.roles);
        words.functions.sort_by_key(|f| f.after);
        words.number_suffixes.sort_by_key(|s| s.stands_alone);
        words.number_words.sort_by_key(|n| match n.kind {
            NumberWordKind::Myriad => 1,
            NumberWordKind::Dozen => 2,
            NumberWordKind::Fraction => 3,
            _ => 0,
        });
        Ok(words)
    }
}

pub struct Vocabulary {
    pub names: BTreeSet<String>,
    pub symbols: BTreeSet<String>,
}

impl Catalog {
    pub fn parser_data(&self, codes: &[String], shown: &str) -> Result<ParserData> {
        self.parser_data_for(codes, shown, &[])
    }

    /// A caller that renders names already has some of the languages.
    /// Reuse their tables while generating the parser's spelling index.
    pub fn parser_data_for(
        &self,
        codes: &[String],
        shown: &str,
        loaded: &[&Language],
    ) -> Result<ParserData> {
        let shared = Shared::load()?;
        let mut languages = vec![];
        let mut spellings = vec![];
        for code in codes {
            let files = language_files(code)?;
            let prepared;
            let language = match loaded.iter().find(|l| l.code == code) {
                Some(existing) => existing,
                None => {
                    prepared = Language::new(self, files)?;
                    &prepared
                }
            };
            languages.push(files.grammar(&shared)?);
            spellings.extend(language.spellings(self)?);
        }
        Ok(ParserData {
            units: self
                .units
                .iter()
                .map(|u| (u.id.clone(), u.unit.clone()))
                .collect::<BTreeMap<_, _>>(),
            spellings,
            clock: self.clock.clone(),
            day: self.day.clone(),
            angles: self.angles.clone(),
            circular: self.circular.clone(),
            languages,
            functions: shared.functions,
            constants: shared.constants,
            number_syntax: shared.number_syntax,
            zones: self.zones(codes, shown)?,
            ignored_endings: shared.ignored_endings,
        })
    }
    pub fn vocabulary(&self) -> Result<Vocabulary> {
        let mut combined = Vocabulary {
            names: BTreeSet::new(),
            symbols: BTreeSet::new(),
        };
        for vocabulary in self.vocabularies()?.into_values() {
            combined.names.extend(vocabulary.names);
            combined.symbols.extend(vocabulary.symbols);
        }
        Ok(combined)
    }
    /// The architecture checks cover both the unit table and the language
    /// used to write the parser. A missing or empty provider is an error.
    pub fn vocabularies(&self) -> Result<BTreeMap<&'static str, Vocabulary>> {
        let code = language_codes().next().ok_or(MalformedTable)?;
        let data = self.parser_data(&[code.into()], code)?;
        let powers = &self
            .unit(role("powers")?)
            .ok_or(Error::UnknownUnit)?
            .dimension;
        let mut names = BTreeSet::new();
        let mut symbols = BTreeSet::new();
        for u in &self.units {
            names.insert(u.id.clone());
            names.insert(u.id.replace('-', " "));
            names.extend(u.prefixes.iter().map(|p| p.id.into()));
        }
        let units = Vocabulary {
            names,
            symbols: BTreeSet::new(),
        };
        let mut names = BTreeSet::new();
        for lang in data.languages {
            names.extend(lang.calendar.months.into_keys());
            names.extend(lang.calendar.weekdays.into_keys());
        }
        for row in lines(include_str!("../data/zones.txt")) {
            let mut parts = row.split('|');
            if parts.next().is_some_and(|id| id.contains('/')) {
                names.extend(parts.map(str::to_owned));
            }
        }
        for s in data.spellings {
            if s.case_sensitive {
                if let [(id, _)] = s.reading.factors.as_slice()
                    && self.unit(id).is_some_and(|u| &u.dimension == powers)
                {
                    symbols.insert(format!("{}2", s.text));
                    symbols.insert(format!("{}3", s.text));
                }
                symbols.insert(s.text);
            } else {
                names.insert(s.text);
            }
        }
        Ok(BTreeMap::from([
            ("units", units),
            ("language", Vocabulary { names, symbols }),
        ]))
    }
}
