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
            "UTC" | "+00:00" => "middle".into(),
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
    for (base, names) in [
        ("stretch", "blip bloop blorp"),
        ("lapse", "zorkling zorklet zork zorkage"),
        ("bulk", "glim heavy-dax"),
        ("space", "wet-dax dollop"),
        ("worth", "frobling dreckling dreck frob"),
        ("buzz", "fizzle"),
        ("glow", "swelter"),
        ("gizmo", "gizmo"),
        ("", "whirl"),
        ("buzz/lapse", "hum"),
        ("space/stretch", "guzzle"),
    ] {
        let dimension = |base: &str| match base {
            "" => Dimension::default(),
            "space" => Dimension::base("stretch").power(&integer(3)),
            _ => Dimension::base(base),
        };
        let rate = base.split_once('/').map(|(a, b)| RateShape {
            numerator: dimension(a),
            denominator: dimension(b),
            written: base == "space/stretch",
        });
        for (pos, name) in names.split_whitespace().enumerate() {
            let part = match name {
                "zork" => Some("zorklet"),
                "zorklet" => Some("zorkling"),
                _ => None,
            };
            let standard = match name {
                "frob" | "frobling" => Some("frob"),
                "dreck" | "dreckling" => Some("dreck"),
                _ => None,
            };
            data.units.insert(
                name.into(),
                CatalogUnit {
                    id: name.into(),
                    dimension: rate
                        .as_ref()
                        .map(|r| r.numerator.quotient(&r.denominator))
                        .unwrap_or_else(|| dimension(base)),
                    size_rank: pos as i32 + 1,
                    calendar_step: name == data.day,
                    angle_group: None,
                    part: part.map(String::from),
                    standard: standard.map(String::from),
                    receives_share: name == "fizzle",
                    counted: name == "gizmo",
                    arbitrary_zero: name == "swelter",
                    rate: rate.clone(),
                    usual: None,
                },
            );
            for place in [UnitPlace::Each, UnitPlace::Alone] {
                let text = PrintedWords::name_of(&World, name, place);
                data.spellings.push(UnitSpelling {
                    name: true,
                    ..spelling(&text, name)
                });
            }
        }
    }
    for (text, id) in [
        ("in", "blip"),
        ("euler", "bloop"),
        ("glim in", "glim"),
        ("zz", "glim"),
        ("zz", "zork"),
        ("sunzorko", "zork"),
        ("zorkosune", "zork"),
        ("unubloop", "bloop"),
        ("enbloop", "bloop"),
        ("unublip", "blip"),
        ("kiomzorke", "zork"),
        ("kiomzorkage", "zorkage"),
        ("zorko", "zork"),
        ("zorkone", "zork"),
        ("zorkletone", "zorklet"),
        ("smidge", "frobling"),
        ("smidge", "dreckling"),
        ("dax", "heavy-dax"),
        ("dax", "wet-dax"),
        ("lap", "zork"),
        ("lap", "zorklet"),
        ("¤", "frob"),
        ("gribble", "frob"),
        ("late gribble", "frob"),
        ("dua gribble", "frob"),
        ("swig", "swelter"),
        ("swig", "fizzle"),
        ("warble", "blip"),
        ("zorkweise", "zork"),
    ] {
        let mut entry = spelling(text, id);
        match text {
            "glim in" => entry.reading.factors.push(("blip".into(), 1)),
            "warble" => entry.reading.factors.push(("zork".into(), -1)),
            "zorkweise" => {
                entry.reading.factors = vec![("zork".into(), -1)];
                entry.written_before = true;
                entry.written_after = false;
            }
            "lap" if id == "zorklet" => entry.regions.push("WW".into()),
            "gribble" => entry.reading.count = integer(1000),
            "¤" | "sunzorko" => entry.written_before = true,
            "unubloop" | "unublip" => entry.singular = Some(Singular::Asked),
            "enbloop" => entry.singular = Some(Singular::Whole),
            _ => {}
        }
        data.spellings.push(entry)
    }
    for role in "per at for over in to into percent of off on by choose modulo article each after before from ago until between and decimal-mark base unix now this next last noon midnight".split_whitespace() {
        language.roles.push(RoleWord{phrase:role.into(),role:role.into(),..Default::default()});
    }
    for row in include_str!("roles.tsv").lines() {
        let mut cols = row.split('\t');
        let phrase = cols.next().unwrap();
        language.roles.push(RoleWord {
            phrase: phrase.into(),
            role: cols.next().unwrap().into(),
            value: cols.next().map(|x| x.parse().unwrap()),
            case_sensitive: matches!(phrase, "T" | "Z"),
        });
    }
    language.operators.push(OperatorWord {
        phrase: "multiplied".into(),
        operator: Operator::Multiply,
    });
    language.operators.push(OperatorWord {
        phrase: "dividita per".into(),
        operator: Operator::Divide,
    });
    language.calendar = CalendarWords {
        months: MONTHS
            .iter()
            .enumerate()
            .map(|(n, name)| (name.to_lowercase(), n as i32 + 1))
            .collect(),
        weekdays: "lun mard mer jov ven sab dim"
            .split_whitespace()
            .enumerate()
            .map(|(n, name)| (name.into(), n as i32 + 1))
            .collect(),
        ..CalendarWords::default()
    };
    data.constants.push(ConstantName {
        phrase: "euler".into(),
        constant: Constant::E,
        circular: false,
    });
    data.functions = Function::ALL
        .iter()
        .map(|&function| FunctionName {
            phrase: format!("{function:?}").to_lowercase(),
            function,
            last_argument: None,
            indexed: false,
            after: false,
        })
        .collect();
    for (n, name) in "nil unu du tri kvar kvin ses hept ok naux dek undek"
        .split_whitespace()
        .enumerate()
    {
        language.number_words.push(NumberWord {
            text: name.into(),
            value: integer(n as i64),
            kind: NumberWordKind::Unit,
        })
    }
    use NumberWordKind as Kind;
    for (text, value, kind) in [
        ("dudek", 20, Kind::Ten),
        ("tridek", 30, Kind::Ten),
        ("sento", 100, Kind::Hundred),
        ("sentaro", 100, Kind::Hundred),
        ("dusento", 200, Kind::Hundreds),
        ("miriado", 10_000, Kind::Myriad),
        ("doz", 12, Kind::Dozen),
        ("mylo", 1000, Kind::Scale),
        ("milion", 1_000_000, Kind::Scale),
        ("duono", 2, Kind::Fraction),
        ("duonajo", 2, Kind::Fraction),
        ("triono", 3, Kind::Fraction),
    ] {
        language.number_words.push(NumberWord {
            text: text.into(),
            value: integer(value),
            kind,
        });
    }
    data.languages.push(language);
    data
}
pub fn parser() -> Parser {
    Parser::new(data(), unitcast_rules::rules()).unwrap()
}
