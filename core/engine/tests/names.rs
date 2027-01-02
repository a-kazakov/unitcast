#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

#[path = "support/batches.rs"]
mod batches;
#[path = "support/meets.rs"]
mod meets;
mod support;
use crate::vocabulary;
use std::collections::{BTreeMap, BTreeSet};
use support::*;
use unitcast::{language_codes, locale_of};
use unitcast_catalog::{BundledZones, Catalog, language_files};
use unitcast_number::decimal;
use unitcast_parser::{
    Expr, Parser, PrintedWords, Query, Reading, UnitPlace, UnitReading, folded_key, is_letter,
};

/// Run complete tables even when several names fail. A single tokenizer
/// change can affect many spellings that share a prefix.
macro_rules! check {
    ($errors:expr, $condition:expr, $($message:tt)*) => {
        if !$condition {
            $errors.push(format!($($message)*));
        }
    };
}

fn parser(catalog: &Catalog, code: &str) -> Parser {
    let data = catalog.parser_data(&[code.into()], code).unwrap();
    Parser::new(data, unitcast_rules::rules()).unwrap()
}

fn query(code: &str) -> Query {
    let r = request(code);
    Query {
        cancelled: None,
        text: String::new(),
        zone: r.zone,
        now: r.now,
        locale: r.locale,
        zones: r.zones,
        choices: vec![],
        seen: vec![],
        local: BTreeSet::new(),
        preferred: BTreeMap::new(),
        languages: BTreeMap::new(),
    }
}

/// The selected unit comes first, followed by all the offered readings.
fn readings(parser: &Parser, q: &Query) -> Vec<String> {
    let Ok(parsed) = parser.parse(q) else {
        return vec![];
    };
    let mut ids = vec![];
    if let Some(Expr::Quantity(_, unit)) = parsed.tree.calculation()
        && let [factor] = unit.as_slice()
        && factor.exponent == 1
    {
        ids.push(factor.id.clone());
    }
    for reading in parsed
        .ambiguous_words
        .into_iter()
        .flat_map(|word| word.options)
    {
        if let Reading::Unit(u) = reading
            && let [(id, _)] = u.factors.as_slice()
        {
            ids.push(id.clone());
        }
    }
    ids
}

#[test]
fn currencies_in_use() {
    let rates = request("en").rates;
    let catalog = Catalog::load().unwrap();
    let parser = parser(&catalog, "en");
    let mut q = query("en");
    let mut failures = vec![];
    let mut count = 0usize;
    let mut check = |text: String, code: &str, first: bool| {
        q.text = text;
        let ids = readings(&parser, &q);
        let n = if first { 1 } else { ids.len() };
        check!(
            failures,
            ids.iter().take(n).any(|id| id == code),
            "{} expected {code}, got {ids:?}",
            q.text
        );
    };
    for line in include_str!("../../data/corpus/currencies-in-use.txt")
        .lines()
        .filter(|s| !s.is_empty() && !s.starts_with('#'))
    {
        let mut row = line.split('|');
        let code = row.next().unwrap();
        let sign = row.next().unwrap();
        let name = row.next().unwrap();
        count = count.saturating_add(1);
        assert!(rates.values.contains_key(code), "{code}");
        let lower = code.to_lowercase();
        for text in [
            format!("10 {code}"),
            format!("{code} 10"),
            format!("{lower}10"),
        ] {
            check(text, code, true);
        }
        check(format!("10{lower}"), code, false);
        check(format!("10 {name}"), code, false);
        check(format!("10 {}", name.to_uppercase()), code, false);
        if !sign.is_empty() {
            for gap in ["", " "] {
                check(format!("{sign}{gap}10"), code, false);
                if !matches!(sign, "R" | "K" | "L" | "Q" | "P" | "D" | "MK" | "S/") {
                    check(format!("10{gap}{sign}"), code, false);
                }
            }
        }
    }
    assert!(count > 145);
    assert!(failures.is_empty(), "{failures:#?}");
}

#[test]
fn every_place_and_time_zone() {
    let catalog = Catalog::load().unwrap();
    let parser = parser(&catalog, "en");
    let words = catalog.language("en").unwrap();
    let mut q = query("en");
    let mut failures = vec![];
    let rows = include_str!("../../data/language/world-places.txt");
    let names = rows
        .lines()
        .filter_map(|line| line.split('|').nth(1))
        .collect::<BTreeSet<_>>();
    assert!(names.len() > 7000);
    // A name of one word that nothing else has is looked up like all the others.
    let units = table(&parser);
    let rules = vocabulary::rule_words("en");
    let is_plain = |name: &str| {
        let key = folded_key(name);
        name.chars().all(is_letter) && !units.contains_key(&key) && !rules.contains(&key)
    };
    for (index, name) in names.into_iter().enumerate() {
        if is_plain(name) && index % 8 != 0 {
            continue;
        }
        q.text = format!("3 pm {name}");
        check!(failures, parser.parse(&q).is_ok(), "{name}");
    }
    let ambiguous = rows
        .lines()
        .filter(|line| line.ends_with("|+"))
        .filter_map(|line| line.split('|').next())
        .collect::<BTreeSet<_>>();
    assert!(ambiguous.len() > 300);
    for name in ambiguous {
        q.text = format!("3 pm {name}");
        let menus = parser
            .parse(&q)
            .map(|p| p.ambiguous_words)
            .unwrap_or_default();
        if menus.len() != 1 {
            failures.push(format!("{name} has {} menus", menus.len()));
            continue;
        }
        let mut seen = BTreeSet::new();
        for option in &menus[0].options {
            let Reading::Zone(place) = option else {
                continue;
            };
            assert!(seen.insert(place), "{name} duplicates {place}");
            q.text = format!("3 pm {place}");
            check!(
                failures,
                parser
                    .parse(&q)
                    .is_ok_and(|parsed| parsed.ambiguous_words.is_empty()),
                "{name}: {place}"
            );
        }
        assert_eq!(seen.len(), menus[0].options.len(), "{name}");
        assert!(seen.len() > 1, "{name}");
    }
    for id in BundledZones::available() {
        q.zone = id.to_string();
        q.text = "3 pm".into();
        let original = parser.parse(&q).unwrap().tree;
        q.text = parser.print(&original, &q.locale, &words).text;
        check!(
            failures,
            parser
                .parse(&q)
                .is_ok_and(|again| original.same_meaning(&again.tree)),
            "{id} prints {}",
            q.text
        );
    }
    assert!(failures.is_empty(), "{failures:#?}");
}

const CLASHES: &[&str] = &["R", "sb", "pm", "MN", "mN", "م.ب", "Gs", "TK", "Grad"];
const WITHOUT_CLEAR_NAME: &[(&str, &str)] = &[
    ("cs", "kin"),
    ("de", "square-decameter"),
    ("he", "coulomb"),
    ("hu", "acre"),
    ("ta", "acre-cent"),
    ("ur", "cup"),
    ("vi", "li"),
];

fn ids(parser: &Parser, q: &mut Query, word: &str) -> Vec<String> {
    q.text = format!("5 {word}");
    readings(parser, q)
}

type Table = BTreeMap<String, BTreeSet<UnitReading>>;

/// Everything that the table of a language has for a name in any case and with any accents.
fn table(parser: &Parser) -> Table {
    let mut table = Table::new();
    for row in &parser.data.spellings {
        let readings = table.entry(folded_key(&row.text)).or_default();
        readings.insert(row.reading.clone());
    }
    table
}

/// What the names mean without any preference. Many units share names, and tables repeat them.
struct Meanings {
    known: BTreeMap<String, Vec<String>>,
    table: Table,
    /// The table of English, for the names that are the same everywhere.
    english: Option<Table>,
    rule_words: BTreeSet<String>,
    /// The parts of the names so far.
    parts: BTreeSet<String>,
    turn: usize,
}

impl Meanings {
    fn new(catalog: &Catalog, parser: &Parser, code: &str) -> Self {
        let words = vocabulary::rule_words(code);
        Self {
            known: BTreeMap::new(),
            table: table(parser),
            english: (code != "en").then(|| table(&self::parser(catalog, "en"))),
            rule_words: words.iter().map(|word| folded_key(word)).collect(),
            parts: BTreeSet::new(),
            turn: 0,
        }
    }

    /// Reading every name would show the same lookup again and again. These are the parts of a name that can make a
    /// difference: its letters, its words that have a meaning in a rule, and the units that share it, unless
    /// they share it in English too. There are none
    /// for a name that has to be read in any case, because the table does not have it for this unit, its case or a sign
    /// decides, or it is short and not the same in English.
    fn parts_of(&self, name: &str, id: &str) -> Option<Vec<String>> {
        let key = folded_key(name);
        let all = self.table.get(&key)?;
        if !all.contains(&UnitReading::single(id)) {
            return None;
        }
        let is_same = self
            .english
            .as_ref()
            .is_some_and(|e| e.get(&key) == Some(all));
        let is_long = name.chars().nth(2).is_some();
        let has_case = name.chars().skip(1).any(char::is_uppercase) && all.len() > 1;
        let is_words = name.chars().all(|c| is_letter(c) || matches!(c, ' ' | '-'));
        if !is_words || !is_same && (!is_long || has_case) {
            return None;
        }
        let words = name.split([' ', '-']).map(folded_key).enumerate();
        let words = words.filter(|(_, word)| self.rule_words.contains(word));
        let words = words.map(|(place, word)| format!("{word} {}", place > 0));
        let mut parts = words.collect::<Vec<_>>();
        parts.extend(name.chars().map(String::from));
        if all.len() > 1 && !is_same {
            parts.push(format!("{all:?}"));
        }
        Some(parts)
    }

    /// All the meanings of a name that should mean this unit. A name without a new part is only read now and then.
    fn of(&mut self, parser: &Parser, q: &mut Query, name: &str, id: &str) -> Vec<String> {
        if let Some(read) = self.known.get(name) {
            return read.clone();
        }
        if let Some(parts) = self.parts_of(name, id) {
            let count = self.parts.len();
            self.parts.extend(parts);
            self.turn = self.turn.saturating_add(1);
            if self.parts.len() == count && !self.turn.is_multiple_of(32) {
                return vec![id.to_owned()];
            }
        }
        let read = ids(parser, q, name);
        self.known.insert(name.to_owned(), read.clone());
        read
    }
}

/// Group by spelling once. Rival readings are local to a name, even for
/// languages whose short forms are shared by hundreds of prefixed units.
fn check_names(catalog: &Catalog, code: &str, failures: &mut Vec<String>) {
    let words = catalog.language(code).unwrap();
    let parser = parser(catalog, code);
    let mut q = query(code);
    q.locale.pairs = false;
    q.locale.hour24 = false;
    // Standard short forms may be typed with just one language enabled,
    // even when that language uses a different script for its own symbols.
    for (symbol, expected) in [
        ("km", "kilometer"),
        ("mi", "mile"),
        ("MHz", "megahertz"),
        ("Mbps", "megabit/second"),
        ("deg", "degree"),
        ("knots", "knot"),
        ("mph", "mile/hour"),
        ("mpg", "mile/gallon"),
        ("psi", "pound-force/inch^2"),
        ("CV", "metric-horsepower"),
        ("PS", "metric-horsepower"),
        ("lb avdp", "pound"),
        ("oz avdp", "ounce"),
    ] {
        q.text = format!("5 {symbol}");
        let found = parser.parse(&q).ok().and_then(|parsed| {
            let Some(Expr::Quantity(_, unit)) = parsed.tree.calculation() else {
                return None;
            };
            Some(unitcast_catalog::key(&unitcast_evaluator::factors(unit)))
        });
        check!(
            failures,
            found.as_deref() == Some(expected),
            "{code}: {symbol} should be {expected}, got {found:?}"
        );
    }
    for source in ["10 km → mi", "120 Hz → 1/s"] {
        q.text = source.to_owned();
        check!(
            failures,
            parser.parse(&q).is_ok_and(|v| v.tree.target.is_some()),
            "{code}: {}",
            q.text
        );
    }
    for source in ["1 au / c", "384400 km / c"] {
        q.text = source.to_owned();
        check!(
            failures,
            parser.parse(&q).is_ok_and(|parsed| matches!(parsed.tree.calculation(),
                Some(Expr::Quantity(_, units)) if units.iter().any(|f| f.id == "light-speed" && f.exponent == -1)
            )),
            "{code}: {source} should divide distance by speed"
        );
    }
    let home = q.locale.region.clone();
    let currencies = catalog
        .currencies
        .iter()
        .map(String::as_str)
        .collect::<BTreeSet<_>>();
    let rare = catalog.rare_prefixes().collect::<BTreeSet<_>>();
    let numbers =
        ["1", "2", "3", "5", "11", "21", "100", "1000000", "1.5"].map(|n| decimal(n).unwrap());
    let places = numbers
        .iter()
        .map(|n| UnitPlace::After(Some(n)))
        .chain([UnitPlace::Each, UnitPlace::Alone])
        .collect::<Vec<_>>();
    let mut meanings = Meanings::new(catalog, &parser, code);
    let mut by_name = BTreeMap::<_, BTreeSet<_>>::new();
    let mut by_reading = BTreeMap::<_, BTreeSet<_>>::new();
    for row in &parser.data.spellings {
        let text = row.text.as_str();
        by_name.entry(text).or_default().insert(&row.reading);
        by_reading.entry(&row.reading).or_default().insert(text);
        if let [(id, _)] = row.reading.factors.as_slice()
            && currencies.contains(id.as_str())
            && text.chars().filter(|c| c.is_alphabetic()).count() > 3
            && text != "marc"
            && !text.to_lowercase().starts_with("marco")
        {
            // Some counted currency names are allowed only before a number.
            // Combining marks can put them above the alphabetic character limit.
            let read = if row.written_after {
                meanings.of(&parser, &mut q, text, id)
            } else {
                q.text = format!("{text} 5");
                readings(&parser, &q)
            };
            check!(
                failures,
                read.contains(id),
                "{code}: {text} expected {id}, got {read:?}"
            );
        }
    }
    let exceptions = include_str!("fixtures/other_meanings.txt")
        .lines()
        .filter(|line| line.split('|').next() == Some(code))
        .flat_map(|line| line.split('|').skip(1))
        .chain(["fw"])
        .collect::<BTreeSet<_>>();
    for row in language_files(code)
        .unwrap()
        .units
        .lines()
        .filter(|s| s.starts_with(char::is_alphabetic))
    {
        let mut fields = row.split('|');
        let id = fields.next().unwrap();
        let names = fields
            .next()
            .unwrap()
            .split(';')
            .map(|s| s.split_once('=').map_or(s, |(_, v)| v))
            .collect::<BTreeSet<_>>();
        for name in names
            .into_iter()
            .filter(|s| !exceptions.contains(s) && !s.contains(char::is_numeric))
        {
            let read = meanings.of(&parser, &mut q, name, id);
            let version = read
                .first()
                .and_then(|other| catalog.unit(other))
                .is_some_and(|unit| unit.dimension == catalog.unit(id).unwrap().dimension);
            check!(
                failures,
                version || read.iter().any(|s| s == id),
                "{code}: CLDR {name} expected {id}, got {read:?}"
            );
        }
    }
    for unit in catalog
        .units
        .iter()
        .filter(|u| u.id == u.usual_id() && !currencies.contains(u.id.as_str()))
    {
        let id = unit.id.as_str();
        let printed = places
            .iter()
            .map(|p| words.name_of(id, *p))
            .collect::<BTreeSet<_>>();
        for name in &printed {
            let read = meanings.of(&parser, &mut q, name, id);
            check!(
                failures,
                read.first() == Some(&unit.id),
                "{code}: {name} expected {id}, got {read:?}"
            );
        }
        if !WITHOUT_CLEAR_NAME.contains(&(code, id)) {
            let mut names = printed.iter().map(String::as_str).collect::<BTreeSet<_>>();
            names.extend(
                by_reading
                    .get(&UnitReading::single(id))
                    .into_iter()
                    .flatten()
                    .copied(),
            );
            let rivals = names
                .iter()
                .flat_map(|n| by_name.get(n).into_iter().flatten().copied())
                .collect::<BTreeSet<_>>();
            for rival in rivals {
                if let [(other, _)] = rival.factors.as_slice()
                    && catalog.unit(other).unwrap().usual_id() == id
                {
                    continue;
                }
                q.preferred.insert(Reading::Unit(rival.clone()), 1000.);
                check!(
                    failures,
                    names
                        .iter()
                        .any(|n| ids(&parser, &mut q, n).first() == Some(&unit.id)),
                    "{code}: {id} next to {rival:?} in {names:?}"
                );
                q.preferred.clear();
            }
        }
        if rare.contains(id) {
            continue;
        }
        for symbol in places
            .iter()
            .map(|p| words.symbol_of(id, *p))
            .collect::<BTreeSet<_>>()
        {
            let read = meanings.of(&parser, &mut q, &symbol, id);
            if !symbol.contains(['·', '⋅']) && !CLASHES.contains(&symbol.as_str()) {
                check!(
                    failures,
                    read.contains(&unit.id),
                    "{code}: {symbol} expected {id}, got {read:?}"
                );
            }
            // The region can only choose between several readings.
            if id != "gigaradian" && read.len() > 1 {
                for region in ["US", "GB"] {
                    q.locale.region = region.into();
                    let read = ids(&parser, &mut q, &symbol);
                    if let Some(other) = read.first().and_then(|s| catalog.unit(s)) {
                        check!(
                            failures,
                            other.usual_id() == id || unit.dimension != other.dimension,
                            "{code} {region}: {symbol} means {other:?}, expected {id}"
                        );
                    }
                }
                q.locale.region.clone_from(&home);
            }
        }
    }
}

/// Languages do not share an engine. Bound simultaneous readers even on
/// machines with many cores, and report differences in table order.
fn in_languages(check: fn(&Catalog, &str, &mut Vec<String>)) {
    let catalog = Catalog::load().unwrap();
    let languages = language_codes().collect::<Vec<_>>();
    let failures = batches::run(&languages, 8, |codes| {
        let mut failures = Vec::new();
        for &code in codes {
            check(&catalog, code, &mut failures)
        }
        failures
    })
    .into_iter()
    .flatten()
    .collect::<Vec<_>>();
    assert!(
        failures.is_empty(),
        "{} failures: {failures:#?}",
        failures.len()
    );
}

#[test]
fn printed_names_and_symbols() {
    in_languages(check_names);
}

fn language_request(code: &str) -> unitcast::Request {
    let mut r = request(code);
    r.now = "2026-12-30T18:00:00Z".parse().unwrap();
    r.zone = "Europe/Luxembourg".into();
    r.count = 5;
    r
}
fn english_line(e: &unitcast::Engine, r: &unitcast::Request, text: &str) -> String {
    let result = e.answer(text, r);
    assert_eq!(result.error, None, "{text}");
    let mut line = result.parsed.unwrap().text;
    if line.contains(['→', '←']) && result.answers.len() > 1 {
        let first = &result.answers[0];
        let target = if first.unit.is_empty() {
            &first.text
        } else {
            &first.unit
        };
        line.push_str(&format!(" ({target})"));
    }
    line
}

#[test]
fn abbreviations_and_versions() {
    in_languages(|catalog, code, failures| {
        let words = catalog.language(code).unwrap();
        if code != "en" {
            for active in [&[code][..], &[code, "en"], &["en", code]] {
                let e = engine(active, "en");
                let r = language_request(active[0]);
                for (text, want) in [
                    ("20 c", "20 degrees Celsius"),
                    ("1 gal", "1 US gallon"),
                    ("5 Gal", "5 galileos"),
                ] {
                    let read = english_line(&e, &r, text);
                    check!(
                        failures,
                        read == want,
                        "{active:?}: {text} read as {read} instead of {want}"
                    );
                }
            }
        }
        let e = engine(&[code, "en"], code);
        let mut r = request(code);
        let regions = [locale_of(code).unwrap().region, "US".into(), "GB".into()];
        for region in regions.into_iter().collect::<BTreeSet<_>>() {
            r.locale.region = region.clone();
            for (query, id, other) in [
                ("100 kW", "horsepower", "metric-horsepower"),
                ("5 L", "gallon", "imperial-gallon"),
                ("50 mL", "fluid-ounce", "fluid-ounce"),
                ("700 L", "gallon", "imperial-gallon"),
            ] {
                let Some(word) = words.plain_names.get(id) else {
                    continue;
                };
                let intended = e.answer(&format!("5 {word}"), &r).units;
                if intended.len() != 1 {
                    failures.push(format!("{code}/{region}: {word} read as {intended:?}"));
                    continue;
                }
                let meant = intended[0].as_str();
                let answers = e.answer(query, &r);
                let keys = answers
                    .answers
                    .iter()
                    .filter_map(|a| a.key.as_deref())
                    .collect::<Vec<_>>();
                check!(
                    failures,
                    keys.contains(&meant)
                        && [id, other]
                            .into_iter()
                            .all(|key| key == meant || !keys.contains(&key)),
                    "{code}/{region}: {query} gives {keys:?}, {word} means {meant}"
                );
            }
        }
    });
}

#[test]
fn language_order_and_writing_systems() {
    for (first, second, cases) in [
        (
            "en",
            "de",
            &[
                ("5 Meilen in km", "5 miles → kilometers"),
                ("10 G", "10 grams"),
            ][..],
        ),
        ("de", "en", &[("10 G", "10 standard gravities")]),
        ("en", "es", &[("5 mil USD in EUR", "5,000,000 USD → EUR")]),
        (
            "es",
            "en",
            &[
                ("5 mil USD in EUR", "5000 USD → EUR"),
                ("€ 5 mil en dólares", "5000 EUR → dólares (USD)"),
            ],
        ),
        (
            "en",
            "tr",
            &[("1 km/s in m/s", "1 kilometer/second → meters/second")],
        ),
        (
            "tr",
            "en",
            &[("1 km/s in m/s", "1 kilometer/hour → meters/second")],
        ),
        ("pl", "en", &[("5 mil km", "5 miles → kilometers")]),
        (
            "ja",
            "en",
            &[
                ("三メートル", "3 meters"),
                ("3ﾒｰﾄﾙ", "3 meters"),
                ("２０ｋｍをマイルで", "20 kilometers → miles"),
                ("5㎞", "5 kilometers"),
                ("5㌔", "5 kilometers"),
                ("百円", "100 JPY"),
                ("500えん", "500 JPY"),
                ("￥５００", "500 JPY"),
                ("500 yen", "500 JPY"),
            ],
        ),
    ] {
        let r = language_request(first);
        let e = engine(&[first, second], "en");
        for &(text, want) in cases {
            assert_eq!(english_line(&e, &r, text), want, "{first}/{second}: {text}");
        }
    }
    let places = |codes: &[&str]| {
        let response = engine(codes, "en").answer("now in London", &language_request("en"));
        assert_eq!(response.error, None);
        response
            .answers
            .into_iter()
            .map(|a| a.text)
            .collect::<Vec<_>>()
    };
    assert_eq!(places(&["en"]), places(&["en", "ar"]));
}

#[test]
fn versions_in_sources_and_targets() {
    let mut errors = vec![];
    let cases = include_str!("../../data/test/versions.txt");
    for code in language_codes() {
        let mut cases = cases
            .lines()
            .filter_map(|line| {
                let (language, case) = line.split_once('|')?;
                (language == code).then_some(case)
            })
            .peekable();
        if cases.peek().is_none() {
            continue;
        }
        let e = engine(&[code], code);
        let r = request(code);
        for case in cases {
            let mut fields = case.split('|');
            let kind = fields.next().unwrap();
            let ids = fields.next().unwrap().split(',').collect::<Vec<_>>();
            for text in fields {
                let result = e.answer(text, &r);
                let correct = match kind {
                    "menu" => result.menus.first().is_some_and(|m| {
                        m.selected == format!("1*{}^1", ids[0])
                            && m.options.iter().map(|o| &o.reading).eq(ids
                                .iter()
                                .map(|id| format!("1*{id}^1"))
                                .collect::<Vec<_>>()
                                .iter())
                    }),
                    "rows" => {
                        result
                            .menus
                            .iter()
                            .all(|m| text.encode_utf16().count() > m.span.end)
                            && result
                                .answers
                                .iter()
                                .filter_map(|a| a.key.as_deref())
                                .eq(ids.iter().copied())
                            && result
                                .answers
                                .iter()
                                .map(|a| &a.unit)
                                .collect::<BTreeSet<_>>()
                                .len()
                                == ids.len()
                    }
                    "one" => {
                        result.menus.is_empty()
                            && result
                                .units
                                .iter()
                                .map(String::as_str)
                                .eq(ids.iter().copied())
                    }
                    _ => panic!("{case}"),
                };
                check!(
                    errors,
                    correct && result.error.is_none(),
                    "{code} {text}: expected {ids:?}, got {:?} {:?} {:?} {:?}",
                    result.error,
                    result.units,
                    result.menus,
                    result
                        .answers
                        .iter()
                        .map(|a| &a.key)
                        .take(3)
                        .collect::<Vec<_>>()
                );
            }
        }
    }
    assert!(errors.is_empty(), "{}", errors.join("\n"));
}

#[test]
fn displayed_spellings_as_amounts_and_targets() {
    in_languages(|catalog, code, errors| {
        use unitcast_parser::Target;
        let stops = include_str!("../../data/language/common/units.txt")
            .lines()
            .find_map(|line| line.strip_prefix("@stops|"))
            .unwrap()
            .chars()
            .collect::<Vec<_>>();
        let words = catalog.language(code).unwrap();
        let p = parser(catalog, code);
        let mut q = query(code);
        let language = language_codes().position(|c| c == code).unwrap();
        let numbers =
            ["1", "2", "3", "5", "11", "21", "100", "1000000", "1.5"].map(|n| decimal(n).unwrap());
        for (number, unit) in catalog.units.iter().enumerate() {
            let id = unit.id.as_str();
            if id != unit.usual_id() {
                continue;
            }
            let places = numbers
                .iter()
                .map(|n| UnitPlace::After(Some(n)))
                .chain([UnitPlace::Each, UnitPlace::Alone]);
            let names = places
                .flat_map(|place| [words.name_of(id, place), words.symbol_of(id, place)])
                .flat_map(|s| [s.replace(stops.as_slice(), ""), s])
                .collect::<BTreeSet<_>>();
            let source = words.name_of(id, UnitPlace::Alone);
            // Each name has one of the two roles, and the other one in other languages.
            for (i, name) in names.iter().enumerate() {
                if meets::meets(2, [language, number, i]) {
                    // A fractional amount keeps a clock marker from replacing the unit.
                    q.text = format!("0.5 {name}");
                    let found = readings(&p, &q);
                    check!(
                        errors,
                        found.iter().any(|s| s == id),
                        "{code} source {name}: {id} missing in {found:?}"
                    );
                    continue;
                }
                let prefix = format!("0.5 {source} → ");
                q.text = format!("{prefix}{name}");
                let parsed = p.parse(&q);
                let ok = parsed.as_ref().is_ok_and(|answer| {
                    matches!(&answer.tree.target, Some(Target::Unit(u)) if matches!(u.as_slice(),[f] if f.id==id && f.exponent==1))
                    || answer.ambiguous_words.iter().any(|w| w.span.start>=prefix.encode_utf16().count() && w.options.contains(&Reading::Unit(UnitReading::single(id))))
                });
                check!(errors, ok, "{code} target {}: {id} missing", q.text);
            }
        }
    });
}

/// Without its stop an abbreviation can have the letters of another spelling. That one leads in every letter case.
#[test]
fn established_spellings_precede_generated_abbreviations() {
    in_languages(|catalog, code, errors| {
        let spellings = catalog.language(code).unwrap().spellings(catalog).unwrap();
        let p = parser(catalog, code);
        let mut q = query(code);
        for generated in spellings.iter().filter(|s| {
            s.abbreviated && s.exact_alternative && s.written_after && !s.text.contains(' ')
        }) {
            let [(id, 1)] = generated.reading.factors.as_slice() else {
                continue;
            };
            let key = folded_key(&generated.text);
            let mut rivals = spellings
                .iter()
                .filter(|s| !s.abbreviated && !s.unlikely && s.written_after)
                .filter(|s| folded_key(&s.text) == key)
                .peekable();
            if rivals.peek().is_none() || rivals.any(|s| s.reading == generated.reading) {
                continue;
            }
            q.text = format!("0.5 {}", generated.text);
            let first = p
                .parse(&q)
                .ok()
                .and_then(|parsed| match parsed.tree.calculation()? {
                    Expr::Quantity(_, unit) => unit.first().map(|f| f.id.clone()),
                    _ => None,
                });
            check!(
                errors,
                first.as_ref() != Some(id),
                "{code} {}: {id} leads",
                generated.text
            );
        }
    });
}

#[test]
fn all_plain_versions_in_every_language() {
    in_languages(|catalog, code, errors| {
        let words = catalog.language(code).unwrap();
        let spellings = words.spellings(catalog).unwrap();
        let e = engine(&[code], code);
        let mut r = request(code);
        r.count = 5;
        // The common qualifiers apply in every script, even where the local
        // version is written after the noun. Collect every noun they qualify.
        let common = include_str!("../../data/language/common/units.txt")
            .lines()
            .filter_map(|line| line.strip_prefix('@')?.split_once('|'))
            .collect::<BTreeMap<_, _>>();
        let language = language_codes().position(|c| c == code).unwrap();
        for (family, line) in include_str!("../../data/units/versions.txt")
            .lines()
            .filter(|line| !line.starts_with('#') && !line.is_empty())
            .enumerate()
        {
            let mut forms = BTreeMap::new();
            for member in line.split(',') {
                let (unit, tags) = member.split_once(':').unwrap();
                let id = unit.split('@').next().unwrap();
                let pattern = common[tags.split(':').next().unwrap()]
                    .split(',')
                    .next()
                    .unwrap();
                forms.insert(id, pattern.split_once('*').unwrap());
            }
            let specific = language_files(code)
                .unwrap()
                .names
                .lines()
                .filter_map(|s| s.strip_prefix("@only|"))
                .flat_map(|s| s.split(','))
                .collect::<BTreeSet<_>>();
            let mut plain = BTreeSet::new();
            for spelling in &spellings {
                if let [(id, 1)] = spelling.reading.factors.as_slice()
                    && let Some(&(prefix, suffix)) = forms.get(id.as_str())
                    && let Some(word) = spelling
                        .text
                        .strip_prefix(prefix)
                        .and_then(|s| s.strip_suffix(suffix))
                    && !specific.contains(word)
                {
                    plain.insert(word);
                }
            }
            assert!(!plain.is_empty(), "{code} {line}");
            // A plain source could also be a currency. Qualify it so
            // the conversion checks only this family's dimension.
            let (prefix, suffix) = forms.values().next().unwrap();
            let reference = format!("{prefix}{}{suffix}", plain.first().unwrap());
            // The guard asks for every plain name, so one of each family is enough here.
            let chosen = (language + family) % plain.len();
            for word in plain.into_iter().skip(chosen).take(1) {
                let amount = e.answer(&format!("5 {word}"), &r);
                let options = amount
                    .menus
                    .iter()
                    .flat_map(|menu| menu.options.iter().map(|o| o.reading.as_str()))
                    .collect::<BTreeSet<_>>();
                let conversion = e.answer(&format!("5 {reference} → {word}"), &r);
                let rows = conversion
                    .answers
                    .iter()
                    .filter_map(|a| a.key.as_deref())
                    .collect::<Vec<_>>();
                let labels = conversion
                    .answers
                    .iter()
                    .map(|a| &a.unit)
                    .collect::<BTreeSet<_>>();
                check!(
                    errors,
                    forms
                        .keys()
                        .all(|id| options.contains(format!("1*{id}^1").as_str())),
                    "{code} {word}: menu {options:?} for {line}"
                );
                check!(
                    errors,
                    forms.keys().all(|id| rows.contains(id)) && labels.len() == rows.len(),
                    "{code} {reference} → {word}: rows {rows:?} {labels:?} for {line}"
                );
                if let [selected] = amount.units.as_slice()
                    && forms.contains_key(selected.as_str())
                {
                    check!(
                        errors,
                        rows.first().copied() == Some(selected.as_str()),
                        "{code} {word} chose {selected}, rows {rows:?}"
                    );
                }
            }
        }
    });
}
