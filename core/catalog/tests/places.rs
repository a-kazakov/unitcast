#![forbid(unsafe_code)]
use jiff::{Timestamp, tz::Offset};
use std::collections::BTreeSet;
use unitcast_catalog::{BundledZones, Catalog, language_codes, language_files, place_key};
use unitcast_parser::ZoneResolver;

#[test]
fn names_and_qualifiers() {
    let catalog = Catalog::load().unwrap();
    let data = catalog.parser_data(&["en".into()], "en").unwrap();
    let z = data.zones;
    let lookup = |phrase: &str| z.meanings_of(phrase, &[]).into_iter().next();
    for (name, id) in [
        ("IST", "Asia/Kolkata"),
        ("cst", "America/Chicago"),
        ("BST", "Europe/London"),
        ("PST", "America/Los_Angeles"),
        ("USA", "America/New_York"),
        ("australia", "Australia/Sydney"),
        ("Japan", "Asia/Tokyo"),
        ("Ushuaia", "America/Argentina/Ushuaia"),
        ("port of spain", "America/Port_of_Spain"),
    ] {
        assert_eq!(lookup(name).unwrap().id, id);
    }
    for (name, shown) in [
        ("nyc", "New York"),
        ("SF", "San Francisco"),
        ("dc", "Washington D.C."),
        ("KL", "Kuala Lumpur"),
        ("bombay", "India"),
        ("Köln", "Cologne"),
        ("saint petersburg", "St. Petersburg, Russia"),
        ("Kiev", "Kyiv"),
        ("mumbai", "India"),
        ("Portland", "Portland, Oregon"),
        ("Portland Oregon", "Portland, Oregon"),
        ("Portland Maine", "Portland, Maine"),
        ("portland, me", "Portland, Maine"),
        ("portland me", "Portland, Maine"),
        ("Texas", "US Central"),
        ("Florida", "Eastern"),
        ("California", "California"),
        ("Mongolia", "Ulaanbaatar"),
        ("Columbus IN", "Columbus, Indiana"),
        ("columbus, in", "Columbus, Indiana"),
    ] {
        assert_eq!(lookup(name).unwrap().name, shown, "{name}");
    }
    for name in [
        "Easter",
        "Atlantis",
        "Portland, Maine, USA",
        "London - Ontario",
        "London-",
        "London,",
        "London'",
        "columbus in",
    ] {
        assert_eq!(lookup(name), None, "{name}");
    }
    for name in ["san", "Rio de", "New", "St."] {
        assert!(z.is_beginning(name));
    }
    // A whole city is complete when the query ends. Before a space,
    // allow a following region to narrow the match.
    for name in ["seattle", "Portland", "Rio de"] {
        assert!(z.can_continue(name), "{name}");
    }
    for name in ["seattle", "atlantis", ""] {
        assert!(!z.is_beginning(name));
    }
    for (id, name) in [
        ("+05:30", "UTC+05:30"),
        ("-03:00", "UTC-03:00"),
        ("+00:00", "UTC"),
        ("America/Vancouver", "Vancouver"),
        ("Europe/London", "London"),
        ("America/Halifax", "Halifax"),
        ("Europe/Lisbon", "Lisbon"),
    ] {
        assert_eq!(z.name_of(id).name, name);
    }
    for id in jiff_tzdb::available() {
        let zone = z.name_of(id);
        assert_eq!(clock(&zone.id), clock(id), "{id}");
        assert_eq!(lookup(&zone.name).unwrap().id, zone.id, "{id}");
    }
}

#[cfg(test)]
fn clock(id: &str) -> [Offset; 2] {
    let zone = BundledZones.resolve(id).unwrap();
    ["2027-01-01T00:00:00Z", "2027-07-01T00:00:00Z"]
        .map(|s| zone.to_offset(s.parse::<Timestamp>().unwrap()))
}

#[test]
fn all_places() {
    assert_eq!(
        [
            "St. John's",
            "Saint Johns",
            "st john’s",
            "Port-au-Prince",
            "port au prince",
            "Tromsø"
        ]
        .map(place_key),
        [
            "st johns",
            "st johns",
            "st johns",
            "port au prince",
            "port au prince",
            "tromso"
        ]
    );
    let catalog = Catalog::load().unwrap();
    let data = catalog.parser_data(&["en".into()], "en").unwrap();
    let w = &data.languages[0];
    let words = w
        .roles
        .iter()
        .map(|r| &r.phrase)
        .chain(w.operators.iter().map(|r| &r.phrase))
        .chain(w.functions.iter().map(|r| &r.phrase))
        .chain(w.number_words.iter().map(|n| &n.text))
        .chain(w.calendar.months.keys())
        .chain(w.calendar.weekdays.keys())
        .map(|s| place_key(s))
        .collect::<BTreeSet<_>>();
    let mut previous = "";
    let mut count = 0;
    let mut missing = Vec::new();
    for line in include_str!("../../data/language/world-places.txt")
        .lines()
        .filter(|s| s.contains('|'))
    {
        let mut fields = line.split('|');
        let key = fields.next().unwrap();
        let name = fields.next().unwrap();
        let id = fields.next().unwrap();
        assert_eq!(place_key(key), key);
        assert!(previous <= key);
        assert!(!words.contains(key), "{key}");
        assert!(!data.zones.meanings_of(key, &[]).is_empty(), "{key}");
        let Some(shown) = data.zones.meanings_of(name, &[]).into_iter().next() else {
            missing.push((line, place_key(name)));
            continue;
        };
        assert_eq!(clock(&shown.id), clock(id), "{line}");
        previous = key;
        count += 1;
    }
    assert!(count > 9000);
    assert!(missing.is_empty(), "{missing:?}");
}

#[test]
fn localized_places() {
    let catalog = Catalog::load().unwrap();
    for code in language_codes() {
        let places = language_files(code).unwrap();
        let source = std::path::Path::new(env!("CARGO_MANIFEST_DIR"))
            .join("../data/language")
            .join(code)
            .join("places.txt");
        let raw = if source.exists() {
            std::fs::read_to_string(source).unwrap()
        } else {
            String::new()
        };
        // Indexing must preserve even aliases which are not zone names.
        let expected = raw
            .lines()
            .filter(|s| !s.starts_with('#') && !s.is_empty())
            .map(|s| s.split_once('|').unwrap())
            .collect::<Vec<_>>();
        assert_eq!(places.place_names().collect::<Vec<_>>(), expected, "{code}");
        let active = [code.to_string()];
        let z = catalog.zones(&active, code).unwrap();
        for (name, forms) in places.place_names() {
            if let Some(known) = z.meanings_of(name, &[]).first() {
                let expected = clock(&known.id);
                for phrase in forms.split('|') {
                    let actual = z.meanings_of(phrase, &active).into_iter().next().unwrap();
                    assert_eq!(clock(&actual.id), expected, "{code} {name} {phrase}");
                }
            }
        }
    }
}

#[test]
fn place_keys_preserve_vowels_and_voicing_marks() {
    assert_eq!(place_key("Málaga"), place_key("Malaga"));
    assert_ne!(place_key("क"), place_key("कि"));
    assert_eq!(place_key("が"), place_key("か\u{3099}"));
    assert_ne!(place_key("は"), place_key("ば"));
    assert_ne!(place_key("ぱ"), place_key("ば"));
}
