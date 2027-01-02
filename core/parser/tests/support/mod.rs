use std::sync::Arc;
use unitcast_number::{One, integer};
use unitcast_parser::*;
pub struct World;

const MONTHS: &[&str] = &[
    "Primo", "Dua", "Tria", "Kvara", "Kvina", "Sesa", "Sepa", "Okto", "Nauxa", "Deka", "Undeka",
    "Dudeka",
];
impl ZoneResolver for World {
    fn resolve(&self, id: &str) -> Option<jiff::tz::TimeZone> {
        let offset = match id {
            "home" => -28800,
            "far away" => 19800,
            _ => 0,
        };
        Some(jiff::tz::TimeZone::fixed(
            jiff::tz::Offset::from_seconds(offset).ok()?,
        ))
    }
}
impl ZoneNames for World {
    fn meanings_of(&self, phrase: &str, _: &[String]) -> Vec<NamedZone> {
        let zone = |id: &str, name: &str| NamedZone {
            source: None,
            id: id.into(),
            name: name.into(),
        };
        let above = zone("far away", "Twin, Up");
        let below = zone("home", "Twin, Down");
        match phrase.to_lowercase().as_str() {
            "twin" => vec![above, below],
            "twin, up" => vec![above],
            "twin, down" => vec![below],
            name @ ("home" | "far away" | "middle") => vec![zone(name, name)],
            _ => vec![],
        }
    }
    fn name_of(&self, id: &str) -> NamedZone {
        let name = match id {
            "UTC" => "middle".into(),
            "home" | "far away" | "middle" => id.into(),
            _ => format!("middle{id}"),
        };
        NamedZone {
            source: None,
            id: id.into(),
            name,
        }
    }
    fn is_beginning(&self, phrase: &str) -> bool {
        phrase.eq_ignore_ascii_case("far")
    }
}
impl PrintedWords for World {
    fn name_of(&self, id: &str, place: UnitPlace<'_>) -> String {
        let one =
            place == UnitPlace::Each || matches!(place,UnitPlace::After(Some(num)) if num.is_one());
        let plain = id.replace('-', " ");
        match id {
            "frob" => "FRB".into(),
            "guzzle" => if one {
                "dollop/9 bloops"
            } else {
                "dollops/9 bloops"
            }
            .into(),
            _ if one => plain,
            _ if id.ends_with("dax") => format!("{plain}es"),
            _ => format!("{plain}s"),
        }
    }
    fn date(&self, y: i32, m: i32, d: i32) -> String {
        format!("{} {d}, {y:04}", MONTHS[m as usize - 1])
    }
    fn time(&self, digits: &str, before: bool) -> String {
        format!("{digits} {}", if before { "early" } else { "late" })
    }
    fn moment(&self, date: &str, time: &str) -> String {
        format!("{date}, {time}")
    }
    fn percent(&self) -> &str {
        "%"
    }
    fn temporal(&self) -> unitcast_parser::TemporalWords<'_> {
        unitcast_parser::TemporalWords {
            now: "now",
            at_zone: "in region",
            date: "date",
            time: "clock",
        }
    }
    fn timestamp(&self) -> &str {
        "unix"
    }
    fn number_base(&self) -> &str {
        "base"
    }
}
pub fn query(text: &str) -> Query {
    Query {
        text: text.into(),
        locale: LocaleData {
            region: "XX".into(),
            decimal_separator: '.',
            group_separator: Some(','),
            date_order: DateOrder::MonthFirst,
            hour24: false,
            pairs: false,
        },
        now: "2026-12-30T05:36:00Z".parse().unwrap(),
        zone: "home".into(),
        zones: Arc::new(World),
        choices: vec![],
        preferred: Default::default(),
        seen: vec![],
        languages: Default::default(),
        local: Default::default(),
        cancelled: None,
    }
}
pub fn read(parser: &Parser, query: &Query) -> String {
    match parser.parse(query) {
        Ok(parsed) => parser.print(&parsed.tree, &query.locale, &World).text,
        Err(error) => format!(
            "{:?}: {}",
            error.reason,
            error.span.text(&query.text).unwrap()
        ),
    }
}
pub fn spelling(name: &str, id: &str) -> UnitSpelling {
    UnitSpelling {
        text: name.into(),
        reading: UnitReading::single(id),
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
        language: None,
        singular: None,
    }
}
pub fn data() -> ParserData {
    let mut data = ParserData {
        units: Default::default(),
        spellings: vec![],
        clock: "zork".into(),
        day: "zorkage".into(),
        angles: vec!["whirl".into()],
        circular: "whirl".into(),
        languages: vec![],
        functions: vec![],
        constants: vec![ConstantName {
            phrase: "pi".into(),
            constant: Constant::Pi,
            circular: true,
        }],
        number_syntax: NumberSyntax {
            exponent_marks: vec!['e', 'E'],
            radix_prefixes: [('x', 16), ('b', 2)].into(),
        },
        zones: Arc::new(World),
        ignored_endings: vec!["=".into(), "?".into()],
    };
    let mut language = LanguageWords {
        code: "invented".into(),
        power_suffixes: vec![PowerWord {
            phrase: "squared".into(),
            exponent: 2,
        }],
        power_prefixes: vec![PowerWord {
            phrase: "cubic".into(),
            exponent: 3,
        }],
        number_suffixes: vec![
            NumberSuffix {
                text: "z".into(),
                factor: integer(1000),
                stands_alone: true,
            },
            NumberSuffix {
                text: "M".into(),
                factor: integer(1_000_000),
                stands_alone: false,
            },
        ],
        ..Default::default()
    };
    for (name, base) in [
        ("blip", "stretch"),
        ("zork", "lapse"),
        ("whirl", ""),
        ("twirl", ""),
    ] {
        let dimension = if base.is_empty() {
            Dimension::default()
        } else {
            Dimension::base(base)
        };
        data.units.insert(
            name.into(),
            CatalogUnit {
                id: name.into(),
                dimension,
                size_rank: i32::from(name != "twirl"),
                ..Default::default()
            },
        );
        for text in [name.to_string(), format!("{name}s")] {
            data.spellings.push(UnitSpelling {
                name: true,
                ..spelling(&text, name)
            });
        }
    }
    data.angles.push("twirl".into());
    for (text, id) in [
        ("¤", "blip"),
        ("Bl.", "blip"),
        ("BLP", "blip"),
        ("BLP", "blip"),
        ("Z/", "zork"),
        ("z", "blip"),
        ("M", "zork"),
        ("tick", "zork"),
        ("tick", "twirl"),
        ("heap of blips", "blip"),
    ] {
        let mut entry = spelling(text, id);
        entry.written_before = matches!(text, "¤" | "Bl." | "Z/")
            || text == "BLP" && data.spellings.iter().any(|s| s.text == text);
        entry.written_after = !(text == "Z/" || text == "BLP" && entry.written_before);
        entry.case_sensitive = matches!(text, "Z/" | "M");
        entry.part = id == "twirl";
        if text == "heap of blips" {
            entry.reading.count = integer(20)
        }
        data.spellings.push(entry);
    }
    for (word, operator) in [
        ("plus", Operator::Add),
        ("pluso", Operator::Add),
        ("shared among", Operator::Divide),
        ("raised to", Operator::Power),
    ] {
        language.operators.push(OperatorWord {
            phrase: word.into(),
            operator,
        });
    }
    for (name, function) in [
        ("root", Function::SquareRoot),
        ("sine", Function::Sine),
        ("biggest", Function::Maximum),
        ("log", Function::Logarithm),
        ("tenlog", Function::Logarithm),
        ("arcsine", Function::ArcSine),
        ("nearest", Function::Round),
        ("pick", Function::Combinations),
    ] {
        data.functions.push(FunctionName {
            phrase: name.into(),
            function,
            last_argument: (function == Function::Logarithm).then(|| integer(10)),
            indexed: name == "log",
            after: false,
        });
    }
    language.number_suffixes.push(NumberSuffix {
        text: "lots".into(),
        factor: integer(1_000_000),
        stands_alone: false,
    });
    data.languages.push(language);
    data
}
pub fn parser() -> Parser {
    Parser::new(data(), vec![]).unwrap()
}
