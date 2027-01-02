#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use std::collections::BTreeSet;
use support::*;
use unitcast::*;
use unitcast_catalog::Catalog;
use unitcast_number::decimal;

/// A deliberately small rate table distinguishes an unsupported rate from
/// an unknown currency, and keeps every test independent of the feed.
struct Reader {
    engine: std::sync::Arc<Engine>,
    r: Request,
}
impl Reader {
    fn new() -> Self {
        let mut r = request("en");
        r.count = 5;
        std::sync::Arc::make_mut(&mut r.rates).values = [("EUR", "0.8"), ("CAD", "1.25")]
            .map(|(code, value)| (code.to_owned(), decimal(value).unwrap()))
            .into();
        std::sync::Arc::make_mut(&mut r.rates).date = "2026-12-29".parse().unwrap();
        Self {
            engine: engine(&["en"], "en"),
            r,
        }
    }
    fn prefer(&mut self, keys: &[&str]) {
        let time = self.r.now.as_millisecond();
        let rows = keys
            .iter()
            .rev()
            .zip(1usize..)
            .map(|(key, n)| format!("{}\t{time}\t{key}", n.saturating_mul(3)))
            .collect::<Vec<_>>();
        self.r.favourites = Scores::decode(&rows.join("\n"));
    }
    fn answer(&self, text: &str) -> Response {
        let a = self.engine.answer(text, &self.r);
        assert_eq!(a.error, None, "{text}");
        assert!(!a.answers.is_empty(), "{text}");
        a
    }
    fn main(&self, text: &str) -> Answer {
        self.answer(text).answers.remove(0)
    }
    fn line(&self, text: &str) -> String {
        self.answer(text).parsed.unwrap().text
    }
    fn texts(&self, text: &str) -> Vec<String> {
        self.answer(text)
            .answers
            .into_iter()
            .map(|a| a.text)
            .collect()
    }
    fn symbols(&self, text: &str) -> Vec<String> {
        self.answer(text)
            .answers
            .into_iter()
            .map(|a| a.unit)
            .collect()
    }
    fn menu(&self, text: &str) -> Menu {
        let menus = self.answer(text).menus;
        assert_eq!(menus.len(), 1, "{text}");
        menus.into_iter().next().unwrap()
    }
    fn pick(&self, text: &str, menu: &Menu, reading: &str) -> Response {
        let mut r = self.r.clone();
        r.picks = vec![Pick {
            start: menu.span.start,
            end: menu.span.end,
            reading: reading.to_owned(),
            default: false,
        }];
        let response = self.engine.answer(text, &r);
        assert_eq!(response.error, None, "{text}: {reading}");
        response
    }
    fn check_main(&self, cases: &[(&str, &str)]) {
        for &(q, want) in cases {
            assert_eq!(self.main(q).text, want, "{q}");
        }
    }
}

#[test]
fn menus_and_spans() {
    let mut e = Reader::new();
    let response = e.answer("8 oz in liters");
    let line = response.parsed.unwrap();
    assert_eq!(line.text, "8 US fluid ounces → liters");
    assert!(
        line.segments
            .iter()
            .any(|s| s.source == Span { start: 2, end: 4 })
    );
    assert_eq!(response.answers[0].text, "0.24 L");
    assert_eq!(response.answers[0].key.as_deref(), Some("liter"));
    e.r.count = 1;
    for (text, first, second, start) in [
        ("8 oz", "8 ounces", "8 US fluid ounces", 2),
        ("20 nm", "20 nanometers", "20 nautical miles", 3),
    ] {
        let menu = e.menu(text);
        assert_eq!(
            menu.span,
            Span {
                start,
                end: start.saturating_add(2)
            }
        );
        let other = menu
            .options
            .iter()
            .find(|o| o.reading != menu.selected)
            .unwrap();
        assert_eq!(e.line(text), first);
        assert_eq!(
            e.pick(text, &menu, &other.reading).parsed.unwrap().text,
            second
        );
    }
}

#[test]
fn local_and_preferred_units() {
    let mut e = Reader::new();
    assert_eq!(e.main("$100 in USD").text, "100.00 USD");
    e.r.local.insert("CAD".into());
    e.check_main(&[
        ("$100 in USD", "80.00 USD"),
        ("100 dollars in USD", "80.00 USD"),
        ("100 US dollars in USD", "100.00 USD"),
        ("25 cents * 100 in USD", "20.00 USD"),
    ]);
    e.r.local.clear();
    let price = e.texts("5 USD/kg");
    e.r.local.insert("mile/hour".into());
    assert_eq!(price, e.texts("5 USD/kg"));
    assert_eq!(e.main("60 km/h").key.as_deref(), Some("mile/hour"));
    e.r.local.clear();
    e.r.count = 1;
    assert_eq!(e.texts("5 km").len(), 1);
    e.r.count = 3;
    assert_eq!(e.main("5 m").text, "16.4 ft");
    e.prefer(&["yard"]);
    assert_eq!(e.main("5 m").text, "5.47 yd");
    e.prefer(&["no-such-unit", "nautical-mile", "nanometer"]);
    assert_eq!(e.line("20 nm"), "20 nautical miles");
    assert_eq!(e.answer("20 nm").units, ["nautical-mile"]);
    e.prefer(&["nanometer", "nautical-mile"]);
    assert_eq!(e.line("20 nm"), "20 nanometers");
    e.prefer(&["fluid-ounce"]);
    assert_eq!(e.line("8 oz"), "8 US fluid ounces");
    assert_eq!(
        e.line("5 USD/lb in dollars/100g"),
        "5 USD/pound → dollars/100 grams"
    );
    assert_eq!(e.line("8 oz in g"), "8 ounces → grams");
}

#[test]
fn combined_units_and_numeric_spans() {
    let mut e = Reader::new();
    e.prefer(&["yard"]);
    let response = e.answer("5 ft to ft+in");
    assert_eq!(response.units, ["foot", "inch", "foot+inch"]);
    assert_eq!(response.answers.len(), 1);
    let a = &response.answers[0];
    assert_eq!(a.units, ["foot"]);
    assert_eq!(a.kind, Kind::Combined);
    assert_eq!(a.text, "5 ft");
    assert_eq!(response.buttons, vec![]);
    e.prefer(&[]);
    assert_eq!(
        e.main("176 cm to ft+in").units,
        ["foot", "inch", "foot+inch"]
    );
    assert_eq!(e.answer("2 miles in mi+ft").units, ["mile", "foot"]);
    for (q, want, parts) in [
        ("176 cm to ft+in", "5 ft 9.29 in", &["5", "9.29"][..]),
        ("-176 cm to ft+in", "−5 ft 9.29 in", &["−5", "9.29"]),
        ("100000 s to h+m+s", "27 h 46 min 40 s", &["27", "46", "40"]),
        ("8 oz", "226.8 g", &["226.8"]),
    ] {
        let response = e.answer(q);
        if q != "8 oz" {
            assert_eq!(response.answers.len(), 1);
        }
        let a = response.answers.iter().find(|a| a.text == want).unwrap();
        assert_eq!(
            a.numbers
                .iter()
                .map(|span| span.text(&a.text).unwrap())
                .collect::<Vec<_>>(),
            parts,
            "{q}"
        );
    }
    for q in [
        "2 + 2",
        "e^(i*pi)",
        "(3 + 4i) * 2",
        "3 pm Tokyo in UTC",
        "in 7 days",
    ] {
        assert!(e.main(q).numbers.is_empty(), "{q}");
    }
    e.prefer(&["foot+inch", "foot"]);
    let response = e.answer("176 cm");
    assert_eq!(response.answers[0].text, "5 ft 9.29 in");
    assert!(response.buttons.iter().all(|word| word.key != "foot+inch"));
}

#[test]
fn localized_units_and_lengths() {
    let mut e = Reader::new();
    e.r.locale = locale_of("de").unwrap();
    e.check_main(&[
        ("176 cm to ft+in", "5 ft 9,29 in"),
        ("1 mile to ft+in", "5.280 ft"),
    ]);
    let grouped = "3 people × 30 USD/(365,25/12 days)/person";
    assert_eq!(e.line(grouped), grouped);
    let line = "20 EUR/(365,2425/12 days) → USD/365,25 days";
    assert_eq!(e.line(line), line);
    assert_eq!(e.menu("1 year").options[2].name, "365,25 days");
    e.engine = engine(&["es"], "es");
    e.r.locale = locale_of("es").unwrap();
    assert_eq!(e.main("1 US gal en L").text, "3,79 l");
}

#[test]
fn versioned_symbols() {
    let mut e = Reader::new();
    let gallons = "1.5 US gallons to US gallons + US pints";
    assert_eq!(e.main(gallons).text, "1 US gal 4 US pt");
    assert_eq!(e.main("5 L").unit, "US gal");
    assert_eq!(e.symbols("5 L in gal"), ["US gal", "imp gal"]);
    assert_eq!(e.main("4 oz in ml").label, "118.29 mL");
    for text in ["1 cup to tbsp+tsp", "1 cup to tsp+tbsp"] {
        assert_eq!(e.texts(text), ["16 tbsp", "15 metric tbsp 2.35 tsp"]);
    }
    for q in ["1 GB in mb", "5 L in gallons"] {
        assert!(
            e.answer(q).answers.iter().all(|a| !a.label.contains('(')),
            "{q}"
        );
    }
    e.r.locale.region = "GB".into();
    e.r.locale.date_order = DateOrder::DayFirst;
    assert_eq!(e.main(gallons).text, "1 US gal 4 US pt");
    assert_eq!(e.main(&format!("-{gallons}")).text, "−1 US gal 4 US pt");
    assert_eq!(e.line("1 US gal 4 US pt"), "1 US gallon + 4 US pints");
    assert_eq!(
        e.symbols("1 gal"),
        ["L", "imp qt", "cups", "imp fl oz", "tbsp"]
    );
    assert_eq!(e.main("5 L").unit, "imp gal");
    assert_eq!(e.main("35 L / 50 s in gpm").unit, "imp gal/min");
    e.r.locale = locale_of("en").unwrap();
    assert_eq!(e.main("100 g to lb+oz").text, "3.53 oz");
    e.prefer(&["fluid-ounce"]);
    e.r.count = 1;
    e.check_main(&[
        ("100 g to lb+oz", "3.53 oz"),
        ("3.53 oz avdp to g", "100.07 g"),
        ("1000 g to lb+oz", "2 lb 3.27 oz"),
    ]);
    assert_eq!(e.line("3.53 oz avdp"), "3.53 oz avdp");
}

#[test]
fn explicit_targets_and_clocks() {
    let mut e = Reader::new();
    for (q, want) in [
        ("1 EUR in usd", "1.25 USD"),
        ("5 miles km", "8.04672 km"),
        ("now in unix", "1798608960"),
        ("now in UTC", "December 30, 2026, 5:36 am UTC"),
    ] {
        assert_eq!(e.texts(q), [want], "{q}");
    }
    assert_eq!(e.texts("6 pm UTC"), e.texts("18:00 UTC"));
    e.r.locale.hour24 = true;
    for (q, want) in [
        ("6 pm UTC in Tokyo", "18:00 UTC at time zone Tokyo"),
        ("12:05 am", "0:05"),
        ("noon", "12:00"),
        ("11:59:30 pm", "23:59:30"),
    ] {
        let line = e.line(q);
        assert_eq!(
            line.split_once("2026, ").map_or(line.as_str(), |(_, s)| s),
            want,
            "{q}"
        );
        let times = e.texts(q);
        assert!(
            times
                .iter()
                .all(|s| !s.contains(" am ") && !s.contains(" pm "))
        );
        assert_eq!(times, e.texts(&line));
    }
    assert_eq!(e.main("now in UTC").text, "December 30, 2026, 5:36 UTC");
}

#[test]
fn calendar_precision() {
    let mut e = Reader::new();
    let text = "December 30, 2026, 9:06:46.816181 am UTC";
    assert_eq!(e.line(text), "December 30, 2026, 9:06:46 am UTC");
    let times = e.texts(text);
    assert_eq!(times[0], "December 30, 2026, 1:06:46 am Pacific");
    assert_eq!(times.last().unwrap(), "1798621606");
    e.check_main(&[
        ("now + 0.4 s", "December 29, 2026, 9:36 pm Pacific"),
        ("today - today", "0 days"),
        ("Jan 4, 2027 - Jan 1, 2027", "3 days"),
        ("(8 am to 4 pm) - (7 am to 3 pm)", "0 h"),
    ]);
    e.r.now = "2026-12-30T05:36:00.999Z".parse().unwrap();
    assert_eq!(e.texts("now in unix"), ["1798608960"]);
}

#[test]
fn printed_assumptions() {
    let e = Reader::new();
    for row in include_str!("fixtures/parsed_assumptions.txt").lines() {
        let (q, want) = row.split_once(" | ").unwrap();
        assert_eq!(e.line(q), want, "{q}");
        assert_eq!(e.line(want), want, "{q}");
        if q.starts_with("Jan") {
            assert_eq!(e.texts(q), e.texts(want));
        }
    }
    assert_eq!(e.main("20 EUR/mo + 0 EUR/mo").text, "20.00 EUR/mo");
    for q in ["1 year in months", "3650 days in decades"] {
        let answers = e.answer(q).answers;
        assert!(answers.len() > 1);
        assert!(answers.iter().all(|a| a.label.contains("days")));
        assert_eq!(
            answers
                .iter()
                .map(|a| &a.label)
                .collect::<BTreeSet<_>>()
                .len(),
            answers.len()
        );
    }
}

#[test]
fn rates_and_dimensions() {
    let e = Reader::new();
    e.check_main(&[
        ("(10 g + 2 g)/kg in 5 kg", "60 g"),
        ("1 hour 30 min per day in 7 days", "10.5 h"),
        ("100 degrees F", "37.78 °C"),
        ("100 ° F", "37.78 °C"),
        ("100 deg F", "37.78 °C"),
        ("100 degrees C", "212 °F"),
        ("(20 EUR + 10 USD)/mo", "28.00 EUR/mo"),
        ("20 EUR + 10 USD", "28.00 EUR"),
        ("10 USD + 20 EUR", "35.00 USD"),
        ("20 EUR + 25 CAD", "36.00 EUR"),
        ("1 AU to c*s", "499 c·s"),
        ("10 A * 1 h in C", "36,000 C"),
        ("5 uF in farads", "0.000005 F"),
    ]);
    assert_eq!(
        e.texts("10 A * 1 h")
            .iter()
            .filter(|s| s.ends_with(" C"))
            .map(String::as_str)
            .collect::<Vec<_>>(),
        ["36,000 C"]
    );
    for price in ["2.79", "3", "3.49", "4.10", "5"] {
        assert!(
            e.symbols(&format!("${price}/gal"))
                .iter()
                .take(3)
                .any(|s| s == "USD/L"),
            "{price}"
        );
    }
    for q in [
        "5 USD",
        "10 EUR / 2 USD",
        "20% off (5 USD + 1 EUR)",
        "(5 km + 2 km)/EUR",
    ] {
        assert!(e.answer(q).uses_rates, "{q}");
    }
    for q in ["5 km", "2 + 2", "now", "sqrt(5)", "20%"] {
        assert!(!e.answer(q).uses_rates, "{q}");
    }
}

#[test]
fn preferred_angles() {
    let mut e = Reader::new();
    assert_eq!(e.texts("asin(1) deg"), ["90°"]);
    assert_eq!(e.texts("round asin(1) deg")[..1], ["90°"]);
    assert_eq!(e.texts("-asin(1) turns"), ["−0.25 turns"]);
    assert_eq!(e.texts("round(asin(0.5) * 180 / pi)"), ["30"]);
    let radians = e.symbols("atan(1)");
    e.prefer(&["celsius"]);
    assert_eq!(radians, e.symbols("atan(1)"));
    for (use_degrees, keys) in [
        (false, &[][..]),
        (false, &["radian", "degree"]),
        (true, &["kilometer", "degree", "radian"]),
    ] {
        e.prefer(keys);
        for row in include_str!("fixtures/open_angles.txt").lines() {
            let mut fields = row.split(" | ");
            let q = fields.next().unwrap();
            let radians = fields.next().unwrap();
            let expected = if use_degrees {
                fields.next().unwrap_or(radians)
            } else {
                radians
            };
            let response = e.answer(q);
            let shown = format!(
                "{} = {}",
                response.parsed.unwrap().text,
                response.answers[0].text
            );
            assert_eq!(shown, expected, "{q} with {keys:?}");
        }
        for q in [
            "asin(1)",
            "asin(0.5)",
            "atan(10)",
            "atan(0.001)",
            "-atan(1)",
            "atan(10) / 2",
        ] {
            assert_eq!(e.main(q).unit, if use_degrees { "°" } else { "rad" }, "{q}");
        }
    }
}

#[test]
fn angle_choices() {
    let mut e = Reader::new();
    let names = [
        "radians",
        "degrees",
        "gradians",
        "arcminutes",
        "arcseconds",
        "turns",
    ];
    for text in ["100 to deg", "sin(30)", "45 deg + 1", "round(atan(1))"] {
        let menu = e.answer(text).menus.pop().unwrap();
        let options = menu
            .options
            .iter()
            .map(|o| o.name.as_str())
            .collect::<Vec<_>>();
        assert_eq!(options, names, "{text}");
    }
    let menu = e.menu("100 to deg");
    e.r.count = 1;
    for (o, want) in
        menu.options
            .iter()
            .zip(["5,729.58°", "100°", "90°", "1.67°", "0.0278°", "36,000°"])
    {
        let a = e.pick("100 to deg", &menu, &o.reading);
        assert_eq!(a.answers.len(), 1);
        assert_eq!(a.answers[0].text, want, "{}", o.name);
    }
    e.r.count = 5;
    for (query, prefs, want) in [
        ("sin(30)", &["turn", "revolution"][..], "turns"),
        ("sin(30)", &["revolution", "turn"], "revolutions"),
        ("3 rev + 1", &["turn"], "revolutions"),
    ] {
        e.prefer(prefs);
        let choices = e
            .answer(query)
            .menus
            .pop()
            .unwrap()
            .options
            .into_iter()
            .map(|o| o.name)
            .filter(|s| s == "turns" || s == "revolutions")
            .collect::<Vec<_>>();
        assert_eq!(choices, [want], "{query}");
    }
    for id in Catalog::load().unwrap().angles {
        e.prefer(&[&id]);
        assert_eq!(e.menu("sin(30)").selected, format!("1*{id}^1"));
    }
    e.prefer(&[]);
    assert_eq!(e.line("3 turns + 1"), "3 turns + 1 turn");
}

#[test]
fn explicit_and_inferred_angles() {
    let mut e = Reader::new();
    let response = e.answer("sin(30)");
    assert!(response.units.is_empty());
    let menu = e.menu("sin(30)");
    let degree = menu.options.iter().find(|o| o.name == "degrees").unwrap();
    assert_ne!(degree.reading, menu.selected);
    let picked = e.pick("sin(30)", &menu, &degree.reading);
    assert_eq!(picked.parsed.unwrap().text, "sin(30 degrees)");
    assert_eq!(picked.units, ["degree"]);
    assert_eq!(e.answer("25 to deg").units, ["degree"]);
    assert_eq!(e.answer("sin(30 deg)").units, ["degree"]);
    e.prefer(&["turn"]);
    assert_eq!(e.line("100 to turns"), "100 radians → turns");
    let text = "100 to revolutions";
    assert_eq!(e.line(text), "100 radians → revolutions");
    let menu = e.menu(text);
    let choice = menu.options.iter().find(|o| o.name == "turns").unwrap();
    e.prefer(&[]);
    assert_eq!(
        e.pick(text, &menu, &choice.reading).answers[0].text,
        "100 rev"
    );
}

#[test]
fn angle_history() {
    let mut e = Reader::new();
    for (query, before, after, answer) in [
        ("sin(pi/2) + cos(60)", true, true, "1.5"),
        ("sin(pi/2) + cos(60)", true, false, "1.5"),
        ("round(atan(1)) in degrees", false, true, "57.3°"),
        ("round(atan(1)) in degrees", true, false, "45°"),
        ("round(atan(1) / 2 s) in deg/s", false, true, "0 °/s"),
    ] {
        e.r.picks.clear();
        e.prefer(if before { &["degree"] } else { &[] });
        let original = e.answer(query);
        e.r.picks = original
            .menus
            .iter()
            .map(|menu| Pick {
                start: menu.span.start,
                end: menu.span.end,
                reading: menu.selected.clone(),
                default: true,
            })
            .collect();
        e.prefer(if after { &["degree"] } else { &[] });
        let again = e.answer(query);
        assert_eq!(
            original.parsed.unwrap().text,
            again.parsed.unwrap().text,
            "{query}"
        );
        assert_eq!(original.answers[0].text, answer, "{query}");
        assert_eq!(again.answers[0].text, answer, "{query}");
    }
}

#[test]
fn rounded_angles_and_ratios() {
    let mut e = Reader::new();
    for (q, line) in [
        ("round(atan(1))", "round(atan(1) radians)"),
        (
            "floor(2 atan(1)) in deg",
            "floor(2 × atan(1) radians) → degrees",
        ),
        (
            "round(atan(1) + 45 deg)",
            "round(atan(1) degrees + 45 degrees)",
        ),
        (
            "round(atan(1) / 2 s) in deg/s",
            "round(atan(1) radians ÷ 2 seconds) → degrees/second",
        ),
        ("round(atan(1)/s)", "round(atan(1) radians/second)"),
    ] {
        assert_eq!(e.line(q), line, "{q}");
    }
    assert_eq!(e.menu("round(atan(1))").span, Span { start: 6, end: 10 });
    e.check_main(&[("round(atan(1) deg)", "45°")]);
    for prefs in [&[][..], &["degree"]] {
        e.prefer(prefs);
        assert_eq!(e.main("round(atan(1)/pi * 180°)").text, "45°");
    }
    let sum = e.answer("atan(1) + 30 min + 1");
    let line = sum.parsed.unwrap().text;
    assert_eq!(line, "atan(1) + 30 arcminutes + 1 arcminute");
    assert_eq!(sum.answers[0].text, e.main(&line).text);
    assert!(sum.answers.iter().any(|a| a.text == "45.52°"));
    e.prefer(&[]);
    let mut used = e.answer("1 year * 2 h/day in hours").units;
    used.push("hour/day".into());
    e.prefer(&used.iter().map(String::as_str).collect::<Vec<_>>());
    assert!(e.symbols("90 degrees").iter().all(|s| !s.contains('/')));
}

#[test]
fn retyping_ambiguous_lines() {
    let mut e = Reader::new();
    let query = "8 oz / 2 cups";
    let menu = e.answer(query).menus.remove(0);
    let picked = e.pick(query, &menu, "1*ounce^1");
    let line = picked.parsed.unwrap().text;
    assert_eq!(line, "8 oz avdp ÷ 2 US cups");
    assert_eq!(picked.answers[0].text, e.main(&line).text);
    let squares = "1.25 meters^2 → meters^2 + millimeters^2";
    assert_eq!(e.line("1.25 m2 in m2 + mm2"), squares);
    assert_eq!(e.line(squares), squares);
    assert_eq!(e.line("1.25 meters^2 → meters^2 + mm^2"), squares);
    assert_eq!(e.answer(squares).answers.len(), 1);
    let powered = "1.25 gigabytes^2 → GB^2 + MB^2";
    assert!(e.answer("1.25 GB2 in GB2 + MB2").many_targets);
    assert_eq!(e.line("1.25 GB2 in GB2 + MB2"), powered);
    assert_eq!(e.line(powered), powered);
    e.r.favourites = Scores::decode("1\t1798608960000\tGBP");
    let price = e.answer("$100 / 5 lb");
    let line = price.parsed.unwrap().text;
    assert_eq!(line, "100 USD ÷ 5 lb");
    assert_eq!(price.answers[0].text, e.main(&line).text);
}

#[test]
fn units_of_the_query_and_its_targets() {
    let e = Reader::new();
    for (q, keys) in [
        ("5 km + 3 mi + 1 km", &["kilometer", "mile"][..]),
        ("$20/h in EUR/h", &["USD/hour", "EUR/hour"]),
        ("2 + 2", &[]),
    ] {
        assert_eq!(e.answer(q).units, keys);
    }
    assert!(
        e.answer("(20 EUR + 10 USD)/mo")
            .units
            .iter()
            .any(|id| id == "/month")
    );
    let buttons = |q: &str| {
        e.answer(q)
            .buttons
            .into_iter()
            .map(|b| b.key)
            .collect::<BTreeSet<_>>()
    };
    let currencies = buttons("50 CAD");
    assert!(currencies.contains("USD"));
    assert!(!currencies.contains("CAD") && !currencies.contains("mile"));
    assert!(buttons("5 km + 3 mi").contains("foot"));
    for text in ["50 CAD in USD", "now"] {
        assert!(buttons(text).is_empty())
    }
    for (q, want) in [
        ("5 ft in", "5 feet → inches"),
        ("2 m in", "2 meters → inches"),
        ("5 ft 3 in in", "5 feet + 3 inches → inches"),
        ("5 ft in cm", "5 feet → centimeters"),
    ] {
        assert_eq!(e.line(q), want);
    }
    for q in ["5 kg in", "10 pounds in", "40 Nm in"] {
        assert_eq!(
            e.engine.answer(q, &e.r).error.map(|error| error.reason),
            Some(Reason::Incomplete),
            "{q}"
        );
    }
}

#[test]
fn least_written_part() {
    let e = Reader::new();
    for row in include_str!("fixtures/least_parts.txt").lines() {
        let (q, want) = row.split_once(" | ").unwrap();
        assert_eq!(e.main(q).text, want, "{q}");
    }
    assert_eq!(e.texts("1 h + 2 s")[1], "60.03 min");
    for q in ["40deg21m3s", "40 deg 21 min 3 sec", "40°21'3\""] {
        assert_eq!(e.main(q).text, "40.3508°");
    }
    assert_eq!(e.main("-40°21'3\"").text, "−40.3508°");
    let texts = e.texts("5 ft 3 in");
    assert_eq!(texts[0], "1.6002 m");
    assert!(texts.iter().any(|s| s == "5.25 ft"));
}

#[test]
fn complex_and_infinite() {
    let e = Reader::new();
    let hidden = e.main("1.0000000000001i");
    assert_eq!(hidden.text, "i");
    assert_eq!(hidden.rounded_at, Some(0));
    assert_eq!(e.main("1i").rounded_at, None);
    for (q, want) in [
        ("(3 + 4i) * (1 - 2i)", &["11 − 2i", "11.18 ∠ −10.3°"][..]),
        ("1/i", &["−i", "1 ∠ −90°"]),
        ("(3 + 4i) ohm", &["(3 + 4i) Ω"]),
        ("2i A", &["2i A"]),
        ("e^(i*pi)", &["−1"]),
        ("5 km / 0 h", &["∞ km/h"]),
        ("ln(0)", &["−∞"]),
        ("tan(90 deg)", &["∞"]),
    ] {
        assert_eq!(e.texts(q), want, "{q}");
    }
}

#[test]
fn error_reasons_and_spans() {
    let e = Reader::new();
    let unknown = e.engine.answer("5 kilometters", &e.r);
    assert_eq!(
        unknown.error,
        Some(Error {
            reason: Reason::UnknownWord,
            span: Span { start: 2, end: 13 }
        })
    );
    assert!(unknown.parsed.is_none());
    let impossible = e.engine.answer("2 + 0/0", &e.r);
    assert_eq!(
        impossible.error,
        Some(Error {
            reason: Reason::Undefined,
            span: Span { start: 4, end: 7 }
        })
    );
    assert_eq!(impossible.parsed.unwrap().text, "2 + 0 ÷ 0");
    assert_eq!(
        e.engine.answer("5 GBP", &e.r).error.unwrap().reason,
        Reason::MissingRate
    );
}

#[test]
fn answer_kinds() {
    let e = Reader::new();
    for (q, kind, want) in [
        ("24 h in days", Kind::Quantity, "1 day"),
        ("90 deg in degrees", Kind::Quantity, "90°"),
        ("3 dollars in cents", Kind::Quantity, "300¢"),
        ("10^3", Kind::Number, "1,000"),
        ("1/2 in percent", Kind::Percent, "50%"),
        ("10 in binary", Kind::Digits, "1010"),
        ("now in unix", Kind::Unix, "1798608960"),
        ("now", Kind::LocalTime, "December 29, 2026, 9:36 pm Pacific"),
        ("tomorrow", Kind::Date, "Wednesday, December 30, 2026"),
    ] {
        let a = e.main(q);
        assert_eq!((a.kind, a.text.as_str()), (kind, want), "{q}");
    }
    assert_eq!(e.texts("now + 3 h")[2], "in 3 h");
}

#[test]
fn date_and_distance() {
    let mut e = Reader::new();
    // A date is not a moment: it has no time in another zone and no Unix time.
    let date = "Tuesday, January 5, 2027";
    assert_eq!(e.texts("jan 5"), [date, "in 7 days"]);
    assert_eq!(e.texts("In 7 days"), [date]);
    assert_eq!(e.texts("dec 29 + 7 days"), [date, "in 7 days"]);
    assert_eq!(e.texts("(date in Tokyo) + 6 days"), [date, "in 7 days"]);
    assert_eq!(e.texts("dec 29 + 7 h").len(), 4);
    assert_eq!(
        e.texts("dec 25, 2026")[..2],
        ["Friday, December 25, 2026", "4 days ago"]
    );
    assert_eq!(
        e.texts("dec 29")[..2],
        ["Tuesday, December 29, 2026", "today"]
    );
    e.check_main(&[
        ("january 1, 2028", "Saturday, January 1, 2028"),
        ("today", "Tuesday, December 29, 2026"),
        ("4 days ago", "Friday, December 25, 2026"),
        ("2 hours ago", "December 29, 2026, 7:36 pm Pacific"),
        ("dec 29 + 7 days", "Tuesday, January 5, 2027"),
        ("jan 5 at 9 am", "January 5, 2027, 9:00 am Pacific"),
    ]);
    // A question about the moment says which one it takes, and so its line has the same answer.
    for (query, line, stamp) in [
        (
            "jan 5 in unix",
            "January 5, 2027, 12:00 am Pacific → unix",
            "1799136000",
        ),
        (
            "jan 5 + 3 days in unix",
            "January 5, 2027 + 3 days + 12:00 am Pacific → unix",
            "1799395200",
        ),
        (
            "date in UTC to unix",
            "date(now at time zone UTC) + 12:00 am → unix",
            "1798588800",
        ),
        (
            "date in Tokyo to UTC to unix",
            "date(now at time zone Tokyo at time zone UTC) + 12:00 am → unix",
            "1798588800",
        ),
    ] {
        assert_eq!(e.line(query), line);
        assert_eq!(e.texts(query), [stamp], "{query}");
        assert_eq!(e.texts(line), [stamp], "{line}");
    }
    for q in ["jan 5", "next friday", "march 3, 1985", "january 1, 2030"] {
        let rows = e.texts(q);
        assert_eq!(rows[0], e.main(&rows[1]).text, "{q}");
    }
    e.r.count = 1;
    assert_eq!(e.texts("today").len(), 1);
}

#[test]
fn a_label_needs_a_duration_only_when_the_symbol_is_shared() {
    let e = Reader::new();
    let answers = e.answer("0.1 uSv/h in mSv/year").answers;
    assert_eq!(answers[0].label, "0.876 mSv/yr (millisieverts; 365 days)");
    assert_eq!(answers[1].label, "8.76e-10 MSv/yr");
    assert_eq!(answers[2].label, "0.8784 mSv/yr (millisieverts; 366 days)");
}

#[test]
fn inferred_values_refer_to_their_source_phrase() {
    let e = Reader::new();
    for (q, idx, start, end) in [
        ("how many AU in a parsec", 0, 15, 16),
        ("how many cups are there in a quart", 0, 27, 28),
        ("3 days for usd/year", 2, 11, 14),
        ("days until dec 31", 1, 0, 10),
        ("how many days until July 4", 1, 9, 19),
    ] {
        let segment = &e.answer(q).parsed.unwrap().segments[idx];
        assert_eq!(
            (segment.source.start, segment.source.end),
            (start, end),
            "{q}"
        );
    }
}

#[test]
fn a_fraction_of_a_duration_and_a_period_in_the_denominator() {
    let e = Reader::new();
    let part = e.answer("5/30 days");
    assert_eq!(part.parsed.unwrap().text, "(5 ÷ 30) days");
    assert_eq!(part.answers[0].text, "4 h");
    let rate = e.answer("5/(30 days)");
    let line = rate.parsed.unwrap();
    assert_eq!(line.text, "5/(30 days)");
    assert_eq!(line.segments[1].source, Span { start: 6, end: 10 });
    assert_eq!(rate.answers[0].text, "0.17 day⁻¹");
    assert_eq!(rate.units, ["day"]);
}

#[test]
fn case_ranks_short_aliases_beside_scales() {
    let e = Reader::new();
    for (q, amount) in [("10 K", "10,000"), ("300k K", "300,000")] {
        let menu = e.menu(q);
        assert!(menu.options.iter().any(|o| o.name == amount));
        assert!(menu.options.iter().any(|o| o.name == "kelvins"));
    }
    for q in ["6.5 K/km * 2 km in K", "1 mm in miles"] {
        let a = e.answer(q);
        assert!(a.error.is_none());
        assert!(
            a.menus
                .iter()
                .flat_map(|m| &m.options)
                .all(|o| !matches!(o.reading.as_str(), "1*kilometer^1" | "1*megameter^1"))
        );
    }
    assert_eq!(e.main("1 mm in miles").text, "0.000000621 mi");
    assert_eq!(e.line("5k in miles"), "5 kilometers → miles");
}

#[test]
fn unfinished_phrases_point_to_the_missing_operand() {
    let e = Reader::new();
    for text in ["=", "?", "how much is", "convert"] {
        let error = e.engine.answer(text, &e.r).error.unwrap();
        let end = text.encode_utf16().count();
        assert_eq!(error.reason, Reason::Incomplete);
        assert_eq!(error.span, Span { start: end, end }, "{text}");
    }
    for text in ["in", "at", "@"] {
        let error = e.engine.answer(text, &e.r).error.unwrap();
        assert_eq!(error.reason, Reason::Syntax, "{text}");
        assert_eq!(
            error.span,
            Span {
                start: 0,
                end: text.len()
            }
        );
    }
}

#[test]
fn unfinished_divisors_and_context_only_words_are_distinct_errors() {
    let e = Reader::new();
    for (text, reason, word) in [
        ("S/", Reason::Incomplete, "/"),
        ("kg/", Reason::Incomplete, "/"),
        ("2 mil e quinhentos", Reason::UnknownWord, "quinhentos"),
        ("Gb", Reason::Syntax, "Gb"),
        ("gb", Reason::Syntax, "gb"),
        ("London", Reason::UnknownWord, "London"),
    ] {
        let issue = e.engine.answer(text, &e.r).error.unwrap();
        assert_eq!(issue.reason, reason, "{text}");
        assert_eq!(issue.span.text(text), Some(word), "{text}");
    }
}

#[test]
fn an_open_group_is_unfinished_even_when_its_operands_do_not_yet_match() {
    let e = Reader::new();
    for (text, last) in [
        ("(20 EUR + 10 s", "s"),
        ("20% off ($80 + 1", "1"),
        ("cos(atan(1) + 45 ft", "ft"),
        ("360 deg / (90 deg - 90 month", "month"),
        (".5 cup to (", "("),
    ] {
        let issue = e.engine.answer(text, &e.r).error.unwrap();
        assert_eq!(issue.reason, Reason::Incomplete, "{text}");
        assert_eq!(issue.span.text(text), Some(last));
    }
    for (text, reason) in [
        ("(20 EUR + 10 s)", Reason::IncompatibleUnits),
        ("(3 + nonsense", Reason::UnknownWord),
        ("3(2", Reason::MissingOperator),
    ] {
        assert_eq!(
            e.engine.answer(text, &e.r).error.unwrap().reason,
            reason,
            "{text}"
        );
    }
}

#[test]
fn region_and_history_reorder_plain_versions_only() {
    let mut e = Reader::new();
    assert_eq!(e.symbols("5 L to qt"), ["US qt", "imp qt"]);
    e.r.locale.region = "GB".into();
    assert_eq!(e.symbols("5 L to qt"), ["imp qt", "US qt"]);
    assert_eq!(e.symbols("5 L to US qt"), ["US qt"]);
    e.prefer(&["long-ton"]);
    assert_eq!(e.line("5 t"), "5 long tons");
    assert_eq!(e.symbols("5 kg to t"), ["UK t", "t", "US t"]);
    assert_eq!(e.symbols("5 kg to short tons"), ["US t"]);
}

#[test]
fn a_button_can_use_another_spelling_of_a_compound_target() {
    for (code, amount, key) in [("af", "7 acre", "foot^2"), ("te", "7 నా.", "mile/hour")] {
        let engine = engine(&[code], code);
        let r = request(code);
        let response = engine.answer(amount, &r);
        let button = response.buttons.into_iter().find(|b| b.key == key).unwrap();
        let edited = engine.answer(&format!("{amount} {}", button.text), &r);
        assert_eq!(edited.answers[0].key.as_deref(), Some(key));
    }
}

#[test]
fn a_secondary_abbreviation_does_not_displace_an_attached_multiplier() {
    let e = engine(&["hr"], "en");
    let r = request("en");
    let a = e.answer("5M G", &r);
    let b = e.answer("5000000 G", &r);
    assert_eq!(a.parsed.unwrap().text, b.parsed.unwrap().text);
}

#[test]
fn an_exact_spelling_precedes_an_abbreviation_without_its_stop_and_accent() {
    let mut e = Reader::new();
    for languages in [["en", "pt"], ["pt", "en"], ["gl", "en"], ["id", "en"]] {
        e.engine = engine(&languages, "en");
        for (text, expected) in [("60 sec in min", "1 min"), ("sec in min", "0.0167 min")] {
            assert_eq!(e.main(text).text, expected, "{languages:?}: {text}");
        }
    }
    for language in ["bs", "hr", "sr"] {
        e.engine = engine(&[language], "en");
        for text in ["7 s → G", "7 G → s"] {
            assert!(e.line(text).contains("365 days"), "{language}: {text}");
        }
    }
}

#[test]
fn an_established_spelling_precedes_a_generated_one_in_any_case() {
    let mut e = Reader::new();
    for (language, text, units, other) in [
        ("sr", "220 v", "volt", "century"),
        ("ru", "220 в", "volt", "century"),
        ("uk", "5 мкв", "microvolt", "meter^2"),
        ("hr", "5 dn", "decinewton", "day"),
        ("sl", "5 sv", "sievert", "light-speed"),
        ("lv", "5 gg", "gigagram", "light-year"),
        ("af", "5 dm²", "decimeter^2", "inch^2"),
        ("pl", "5 stop", "foot", "degree"),
        ("es", "90 grad", "degree", "gigaradian"),
    ] {
        e.engine = engine(&[language], "en");
        let answer = e.engine.answer(text, &e.r);
        assert_eq!(answer.units, [units], "{language}: {text}");
        let options = answer.menus.iter().flat_map(|m| &m.options);
        let other = other.split_once('^').unwrap_or((other, "1"));
        let other = format!("1*{}^{}", other.0, other.1);
        assert!(
            options.clone().any(|o| o.reading == other),
            "{language}: {text} without {other}"
        );
    }
    e.engine = engine(&["af"], "en");
    assert_eq!(e.main("5 dm² in cm²").text, "500 cm²");
    // Each special length of a month would be another entry next to the meter.
    e.engine = engine(&["es"], "en");
    let answer = e.engine.answer("5 m", &e.r);
    let options = answer.menus[0].options.iter().map(|o| o.reading.as_str());
    let months = options.filter(|o| o.contains("month")).collect::<Vec<_>>();
    assert_eq!(months, ["1*month^1"]);
    e.engine = engine(&["sr"], "en");
    assert_eq!(e.main("220 v / 10 A").text, "22 Ω");
}

#[test]
fn a_derived_rate_leaves_a_unit_with_its_ending_after_a_number() {
    let mut e = Reader::new();
    for (language, text, expected) in [
        ("ml", "100 കിമീക്ക് മൈൽ", "62.14 mi"),
        ("kn", "5 ಕಿ.ಮೀಗೆ", "3.11 mi"),
        ("th", "12 กก ละ", "26.46 lb"),
        ("th", "20 EUR กกละ", "25.00 USD/kg"),
    ] {
        e.engine = engine(&[language], "en");
        assert_eq!(e.main(text).text, expected, "{language}: {text}");
    }
}

#[test]
fn a_rate_with_a_spelling_of_its_own_follows_the_region_of_its_unit() {
    for (language, region, text, answers) in [
        (
            "de",
            "US",
            "5 l/100km in mpg",
            &["47.04 US mpg", "56.5 imp mpg"][..],
        ),
        ("es", "GB", "30 mi/gal en km/l", &["10.62 km/L"]),
        ("ar", "GB", "30 US mpg → km/L", &["12.75 km/L"]),
        ("ko", "IE", "30 gpm → L/min", &["136.38 L/min"]),
        (
            "ja",
            "IE",
            "100 L/min → gpm",
            &["22 imp gal/min", "26.42 US gal/min"],
        ),
    ] {
        let mut r = request("en");
        r.locale.region = region.into();
        let result = engine(&[language, "en"], "en").answer(text, &r);
        let texts = result.answers.iter().map(|a| a.text.as_str());
        assert_eq!(
            texts.collect::<Vec<_>>(),
            answers,
            "{language} {region}: {text}"
        );
    }
    // The common short form of the second precedes a derived one.
    assert_eq!(
        engine(&["pt"], "pt").answer("12 sec", &request("en")).units,
        ["second"]
    );
}

#[test]
fn a_region_chooses_a_ton_only_between_customary_ones() {
    let mut r = request("en");
    r.locale.region = "GB".into();
    for (language, text, unit) in [
        ("en", "1 ton", "long-ton"),
        ("en", "1 US ton", "short-ton"),
        ("en", "1 t", "tonne"),
        ("es", "1 tonelada", "tonne"),
        ("ja", "1トン", "tonne"),
    ] {
        let answer = engine(&[language], "en").answer(text, &r);
        assert_eq!(answer.units, [unit], "{language}: {text}");
    }
}

#[test]
fn a_qualified_spelling_can_also_introduce_a_rate() {
    let mut e = Reader::new();
    for languages in [["en", "de"], ["de", "fi"]] {
        e.engine = engine(&languages, "en");
        for (unit, expected) in [
            ("gal", "1.32 EUR/L"),
            ("pt", "10.57 EUR/L"),
            ("fl oz", "169.07 EUR/L"),
            ("floz", "169.07 EUR/L"),
            ("qt", "5.28 EUR/L"),
        ] {
            let text = format!("5 EUR am {unit} → EUR/L");
            assert_eq!(e.main(&text).text, expected, "{languages:?} {text}");
        }
        if languages.contains(&"en") {
            assert_eq!(e.main("5 EUR am fluid ounce → EUR/L").text, "169.07 EUR/L");
        }
    }
}

#[test]
fn numeric_and_unit_readings_survive_changes_of_case() {
    let mut e = Reader::new();
    e.r = request("en");
    for (language, variants, units) in [
        (
            "el",
            &["τ", "Τ"][..],
            &["tonne", "short-ton", "long-ton"][..],
        ),
        ("nl", &["DZD", "dzd", "Dzd"][..], &["DZD"][..]),
    ] {
        e.engine = engine(&[language], "en");
        for name in variants {
            let text = format!("5 {name}");
            let menu = e.menu(&text);
            assert!(
                menu.options.iter().any(|o| o.reading.starts_with('~')),
                "{text}"
            );
            for unit in units {
                let reading = format!("1*{unit}^1");
                assert!(menu.options.iter().any(|o| o.reading == reading), "{text}");
                assert!(
                    e.pick(&text, &menu, &reading)
                        .units
                        .contains(&unit.to_string()),
                    "{text}"
                );
            }
        }
    }
}

#[test]
fn a_connector_after_a_unit_can_resemble_a_longer_spelling() {
    let mut e = Reader::new();
    for languages in [&["en"][..], &["en", "pl"], &["ar", "en"], &["ko", "en"]] {
        e.engine = engine(languages, "en");
        for (text, expected) in [
            ("how many oz in a lb", "16 oz"),
            ("how many oz in one pound", "16 oz"),
            ("how many oz in a cup", "8 US fl oz"),
            ("how many oz in a kg", "35.27 oz"),
            ("ml in a L", "1,000 mL"),
        ] {
            assert_eq!(e.main(text).text, expected, "{languages:?}: {text}");
        }
    }
    e.engine = engine(&["en", "es"], "en");
    assert_eq!(e.main("ml in a L").text, "1,000 mL");
}

#[test]
fn a_phrase_menu_uses_the_complete_source_span() {
    let e = Reader::new();
    for (text, expected) in [("5 am PT", "2.37 L"), ("5 am PT - 4 am PT", "1 US pt")] {
        let answer = e.answer(text);
        assert!(
            answer
                .parsed
                .as_ref()
                .unwrap()
                .text
                .contains("5:00 am Pacific")
        );
        let menu = answer
            .menus
            .iter()
            .find(|m| (m.span.start, m.span.end) == (2, 7))
            .unwrap();
        let choice = menu
            .options
            .iter()
            .find(|o| o.reading == "1*pint^1")
            .unwrap();
        assert_ne!(menu.selected, choice.reading);
        let measure = e.pick(text, menu, &choice.reading);
        assert_eq!(measure.answers[0].text, expected);
        let back = measure.menus.iter().find(|m| m.span == menu.span).unwrap();
        assert!(back.options.iter().any(|o| o.reading == menu.selected));
        assert_eq!(
            e.pick(text, back, &menu.selected).answers[0].text,
            answer.answers[0].text
        );
    }
}

#[test]
fn qualified_units_respect_clocks_and_case() {
    let mut e = Reader::new();
    assert_eq!(e.main("1 m 80").text, "5.91 ft");
    assert_eq!(e.main("2 * lb 8").text, "6");
    assert_eq!(e.main("25 amer pt to L").text, "11.83 L");
    for (names, product, target, answer) in [
        (["am gal", "am. gal", "amgal"], "2 US gal", "L", "7.57 L"),
        (["am pt", "am. pt", "ampt"], "2 US pt", "L", "0.95 L"),
        (["am t", "am. t", "amt"], "2 US t", "kg", "1,814.37 kg"),
    ] {
        for unit in names {
            let amount = format!("(5 am PT - 4 am PT) * 2 {unit}/h");
            assert_eq!(e.main(&amount).text, product, "{amount}");
            assert_eq!(
                e.main(&format!("{amount} to {target}")).text,
                answer,
                "{amount}"
            );
            let reversed = format!("2 {unit}/h * (5 am PT - 4 am PT) to {target}");
            assert_eq!(e.main(&reversed).text, answer, "{reversed}");
        }
    }
    assert_eq!(e.main("5 am pt to L").text, "2.37 L");
    assert_eq!(e.main("1 mi/am gal to km/L").text, "0.43 km/L");
    assert_eq!(e.main("1 km/L to mi/am gal").text, "2.35 US mpg");
    for text in ["5am PT", "5 am PT", "five am PT"] {
        assert!(e.line(text).contains("5:00 am Pacific"), "{text}");
    }
    assert_eq!(e.line("00.30 am PT"), e.line("00:30 am PT"));
    assert!(e.line("5.30 am PT").contains("5:30 am Pacific"));
    e.engine = engine(&["fi"], "en");
    for text in [
        "5 am PT",
        "5am PT",
        "00.30 am PT",
        "5 am pt",
        "5am pt",
        "00.30 am pt",
    ] {
        assert!(e.line(text).contains("Pacific"), "{text}");
    }
    assert_eq!(e.main("5 amer pt → L").text, "2.37 L");
    assert_eq!(e.main("5 am pt → L").text, "2.37 L");
    assert_eq!(e.main("1 am. tn → kg").text, "907.18 kg");
    e.engine = engine(&["en", "fi"], "en");
    assert!(e.main("5:30 am PT to ET").text.ends_with("8:30 am Eastern"));
    assert_eq!(e.main("(5 am pt - 4 am pt) * 2 am pt/h → L").text, "0.95 L");
    for text in [
        "5 am gal to am qt",
        "5 am. gal to am. qt",
        "5 amgal to amqt",
    ] {
        assert_eq!(e.main(text).text, "20 US qt", "{text}");
    }
    assert_eq!(e.main("5 am pt → L").text, "2.37 L");
    for languages in [["fi", "en"], ["en", "de"]] {
        e.engine = engine(&languages, "en");
        for (text, expected) in [
            ("10 am - 8 am PT", "2 h"),
            ("8 am - 9 am PT", "−1 h"),
            ("8 am PT - 9 am", "−1 h"),
            ("5 tons in kg", "4,535.92 kg"),
        ] {
            assert_eq!(e.main(text).text, expected, "{text}");
        }
    }
    e.engine = engine(&["en"], "en");
    assert_eq!(e.main("1 u.s.gal in L").text, "3.79 L");
    assert_eq!(e.main("1 us gal in l").text, "3.79 L");
    assert_eq!(e.main("1 us fl oz to ml").text, "29.57 mL");
    assert_eq!(e.main("1 l in us gal").text, "0.26 US gal");
    e.prefer(&["troy-pound", "troy-ounce"]);
    assert_eq!(e.main("1 lb avdp to g").text, "453.59 g");
    assert_eq!(e.main("1 oz avdp to g").text, "28.35 g");
    assert_eq!(e.symbols("1 kg to lb avdp"), ["lb"]);
    e.engine = engine(&["de"], "en");
    e.prefer(&["horsepower", "kilogram"]);
    assert_eq!(e.main("100 PS in kW").text, "73.55 kW");
    assert_eq!(e.main("100 ps in kW").text, "73.55 kW");
    e.engine = engine(&["es"], "en");
    for symbol in ["CV", "cv"] {
        assert_eq!(e.main(&format!("100 {symbol} en kW")).text, "73.55 kW");
        assert_eq!(
            e.main(&format!("100 kW en {symbol}")).key.as_deref(),
            Some("metric-horsepower")
        );
    }
}

#[test]
fn standard_symbols_keep_their_meaning_beside_a_preferred_unit() {
    let mut e = Reader::new();
    e.prefer(&["horsepower", "troy-pound", "troy-ounce"]);
    let mut failures = vec![];
    for code in ["es", "ar", "ko", "ja"] {
        e.engine = engine(&[code], "en");
        for (name, other, unit) in [
            ("CV", "kW", "metric-horsepower"),
            ("PS", "kW", "metric-horsepower"),
            ("lb avdp", "g", "pound"),
            ("oz avdp", "g", "ounce"),
        ] {
            let source = e.engine.answer(&format!("100 {name} → {other}"), &e.r);
            let target = e.engine.answer(&format!("100 {other} → {name}"), &e.r);
            let keys = target
                .answers
                .iter()
                .map(|row| row.key.as_deref())
                .collect::<Vec<_>>();
            if source.units.first().map(String::as_str) != Some(unit) || keys != [Some(unit)] {
                failures.push(format!(
                    "{code} {name} as source {:?}, as target {keys:?}",
                    source.units
                ));
            }
        }
    }
    assert!(failures.is_empty(), "{}", failures.join("\n"));
}
