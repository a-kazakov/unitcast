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
    engine: Engine,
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
        ["L", "US qt", "cups", "US fl oz", "tbsp"]
    );
    assert_eq!(e.main("5 L").unit, "imp gal");
    assert_eq!(e.main("35 L / 50 s in gpm").unit, "US gal/min");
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
        ("6 pm UTC in Tokyo", "18:00 UTC → Tokyo"),
        ("12:05 am", "0:05 Pacific"),
        ("noon", "12:00 Pacific"),
        ("11:59:30 pm", "23:59:30 Pacific"),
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
fn a_number_after_a_unit_has_its_part() {
    let e = engine(&["en"], "en");
    let r = request("en");
    for (q, parsed) in [
        ("5 ft 11", "5 feet + 11 inches"),
        ("1 m 80", "1 meter + 80 centimeters"),
        ("1 kg 500", "1 kilogram + 500 grams"),
        ("11 st 4", "11 stone + 4 pounds"),
        ("1 week 2", "1 week + 2 days"),
        ("1 day 5", "1 day + 5 hours"),
        ("40 deg 21", "40 degrees + 21 arcminutes"),
        ("5 usd 50", "5 USD + 50 US cents"),
        ("5 gbp 50", "5 GBP + 50 pence"),
        ("5 mxn 50", "5 MXN + 50 Mexican centavos"),
        ("5 kwd 250", "5 KWD + 250 Kuwaiti fils"),
        ("10 pesos 50 centavos", "10 MXN + 50 Mexican centavos"),
        ("5 dirhams 50 fils", "5 AED + 50 UAE fils"),
    ] {
        assert_eq!(e.answer(q, &r).parsed.unwrap().text, parsed, "{q}");
    }
    // Neither a currency without a part nor a unit without a smaller one of its own takes a number.
    for q in ["500 jpy 50", "5 btc 50", "5 gal 2"] {
        assert!(e.answer(q, &r).error.is_some(), "{q}");
    }
}

#[test]
fn preferred_angles() {
    let mut e = Reader::new();
    assert_eq!(e.texts("asin(1) deg"), ["90°"]);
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
        for q in ["asin(1)", "atan(10)", "atan(10) * 2"] {
            assert_eq!(e.main(q).unit, if use_degrees { "°" } else { "rad" }, "{q}");
        }
        // As for every other amount, a small number leads with a smaller unit.
        for (q, unit) in [("asin(0.5)", "°"), ("-atan(1)", "°"), ("atan(0.001)", "′")] {
            assert_eq!(e.main(q).unit, unit, "{q}");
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
        ("round(atan(1))", "round(atan(1) → radians)"),
        (
            "floor(2 atan(1)) in deg",
            "floor(2 × (atan(1) → radians)) → degrees",
        ),
        (
            "round(atan(1) + 45 deg)",
            "round((atan(1) → degrees) + 45 degrees)",
        ),
        (
            "round(atan(1) / 2 s) in deg/s",
            "round((atan(1) → radians) ÷ 2 seconds) → degrees/second",
        ),
        ("round(atan(1)/s)", "round((atan(1) → radians)/second)"),
    ] {
        assert_eq!(e.line(q), line, "{q}");
    }
    assert_eq!(e.menu("round(atan(1))").span, Span { start: 6, end: 10 });
    e.check_main(&[
        ("round(atan(1) in deg)", "45°"),
        ("atan(1) * (0.5 in %) + 1", "1.392699082"),
    ]);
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
fn one_precision_for_every_amount() {
    let e = Reader::new();
    for unit in [
        "m", "°", "rad", "turns", "h", "kWh", "L/100km", "°C", "mph", "K/s",
    ] {
        for (value, number) in [
            ("1234567/10000", "123.46"),
            ("12345/1000", "12.345"),
            ("1/3", "0.33"),
            ("1/300", "0.00333"),
        ] {
            let answer = e.main(&format!("{value} {unit} in {unit}"));
            assert_eq!(answer.number, number, "{value} {unit}");
        }
    }
    assert_eq!(e.main("1234567/10000 * i * (1 m)").text, "123.46i m");
    // The form of the query and the place of the row say nothing about the digits.
    for (q, main) in [
        ("1 h + 2 s", "1 h"),
        ("3602/3600 * 1 h", "1 h"),
        ("20deg + 2m + 3s in deg", "20.03°"),
        ("40deg21m3s", "40.35°"),
        ("5 h 20 min", "5.33 h"),
        ("1.23456789 in in ft+in", "1.23 in"),
        ("5 ft + 1.23456789 in in ft+in", "5 ft 1.23 in"),
    ] {
        assert_eq!(e.main(q).text, main, "{q}");
    }
    assert_eq!(e.texts("1 h + 2 s")[1], "60.03 min");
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
        (
            "(3 + 4i) ohm",
            &["(3 + 4i) Ω", "(3,000 + 4,000i) mΩ", "(0.003 + 0.004i) kΩ"],
        ),
        ("2i A", &["2i A", "2,000i mA"]),
        ("e^(i*pi)", &["−1"]),
        ("5 km / 0 h", &["∞ km/h", "0 min/km"]),
        ("ln(0)", &["−∞"]),
        ("tan(90 deg)", &["∞"]),
    ] {
        let texts = e.texts(q);
        assert_eq!(&texts[..want.len()], want, "{q}");
    }
    // The value of an amount does not choose its units. Only a set needs a real number.
    for unit in [
        "m", "ohm", "N", "USD", "km/h", "L/100km", "deg", "rad", "N*m",
    ] {
        let keys = |number: &str| {
            let rows = e.answer(&format!("{number} * (1 {unit})")).answers;
            let keys = rows.into_iter().filter_map(|a| a.key);
            keys.filter(|key| !key.contains('+'))
                .collect::<BTreeSet<_>>()
        };
        assert_eq!(keys("(3 + 4i)"), keys("5"), "{unit}");
        assert_eq!(keys("inf"), keys("1"), "{unit}");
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
        ("tomorrow", Kind::LocalTime, "Wednesday, December 30, 2026"),
    ] {
        let a = e.main(q);
        assert_eq!((a.kind, a.text.as_str()), (kind, want), "{q}");
    }
    assert_eq!(e.texts("now + 72 h")[2], "in 3 days");
}

#[test]
fn the_same_moment_has_the_same_distances() {
    let e = Reader::new();
    let far = ["Friday, January 5, 2035", "in 2,929 days", "in 8.02 yr"];
    for q in ["jan 5 2035", "jan 5 2034 + 365 days", "in 2929 days"] {
        let mut want = far.to_vec();
        want.retain(|row| q.replace("2929", "2,929") != *row);
        assert_eq!(e.texts(q), want, "{q}");
    }
    let near = ["Tuesday, January 19, 2027", "in 21 days"];
    for (q, rows) in [
        ("jan 19", 2),
        ("in 3 weeks", 2),
        ("in 21 days", 1),
        ("today + 21 d", 1),
        ("21 days from today", 1),
    ] {
        assert_eq!(e.texts(q), near[..rows], "{q}");
    }
    // Only a query that says so means today on every day.
    assert_eq!(e.texts("dec 29")[1], "today");
    assert_eq!(e.texts("today").len(), 1);
    for (q, has_distance) in [("now + 2 hours", false), ("11:36 pm", true)] {
        assert_eq!(
            e.texts(q).contains(&"in 2 h".to_owned()),
            has_distance,
            "{q}"
        );
    }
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
            "January 5, 2027, 12:00 am Pacific + 3 days → unix",
            "1799395200",
        ),
        (
            "date in UTC to unix",
            "December 30, 2026, 12:00 am UTC → unix",
            "1798588800",
        ),
        (
            "date in Tokyo to UTC to unix",
            "December 30, 2026, 12:00 am UTC → unix",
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
fn an_explicit_case_restriction_applies_to_short_aliases() {
    let e = Reader::new();
    for q in ["10 K", "300k K", "6.5 K/km * 2 km in K"] {
        let a = e.answer(q);
        assert!(a.error.is_none());
        assert!(a.menus.is_empty());
        assert!(a.readings.is_empty());
    }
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
        ("5 mil", Reason::UnknownWord, "mil"),
        ("2 mil e quinhentos", Reason::UnknownWord, "mil"),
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
