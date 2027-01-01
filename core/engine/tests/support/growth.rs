use super::{World, repeated};
use unitcast_parser::{PrintedWords, UnitPlace};

const LIMIT: u64 = 500_000_000;
const LONG: usize = 100;

fn work(world: &World, query: &str) -> (u64, usize) {
    let mut choices = 0;
    let bytes = allocation_counter::measure(|| {
        if let Ok(p) = world.parse(query) {
            choices = p.ambiguous_words.len();
            world.print(&p.tree, false);
        }
    })
    .bytes_total;
    assert!(bytes < LIMIT, "{bytes} bytes for {:.30}", query);
    (bytes, choices)
}

fn linear(world: &World, chain: impl Fn(usize) -> String, per_reading: bool) {
    let long = chain(LONG);
    let (large, choices) = work(world, &long);
    let (small, _) = work(world, &chain(LONG / 4));
    let extra = if per_reading {
        4000 * choices as u64 * LONG as u64
    } else {
        0
    };
    assert!(
        large.saturating_sub(extra) * 2 < small * 13,
        "{:.30} in {} grows from {small} to {large}, {choices} choices",
        long,
        world.p.data.languages.last().unwrap().code
    );
}

#[test]
fn bounded_allocations_on_a_phone_stack() {
    let w = World::new(&["en", "ko", "de"]);
    std::thread::Builder::new()
        .stack_size(512 * 1024)
        .spawn(move || {
            for opener in ["between ", "from "] {
                let query = opener.repeat(31) + "5";
                assert_eq!(
                    w.parse(&query).err().map(|e| e.reason),
                    Some(unitcast_parser::Reason::TooComplex),
                    "{query}"
                );
            }
            for chain in [
                (|n| repeated("1", 4 * n, "+")) as fn(usize) -> String,
                |n| "9:00".to_owned() + &" + 1 min".repeat(3 * n),
                |n| repeated("8 oz", n, " + "),
                |n| repeated("5 m per min", n, " + "),
                |n| repeated("7", n, " x ") + " km",
                |n| "1".to_owned() + &"!".repeat(4 * n),
                |n| repeated("in", n, " "),
                |n| "average of ".to_owned() + &repeated("8 oz", n, ", "),
                |n| repeated("max 1,2", n, " + "),
                |n| repeated("1 of 2", n, " + ") + " in %",
                |n| repeated("(1 + 2) of 3", n, " + ") + " in %",
                |n| repeated("1", n, " of ") + " in %",
                |n| repeated("20", n, " as % of "),
                |n| "(".to_owned() + &repeated("1", n, " + ") + ") of 2 in %",
                |n| repeated("today in Tokyo", n, " "),
                |n| repeated("$3 each for 5 items", n, " + "),
                |n| repeated("$3 each for 8 oz", n, " + "),
                |n| "8 hours each at $3/h".to_owned() + &" for 2 kg".repeat(n),
                |n| "5 * ".to_owned() + &repeated("ft", n, " * "),
            ] {
                linear(&w, chain, false)
            }
        })
        .unwrap()
        .join()
        .unwrap();
}
#[test]
fn ambiguities_in_each_language_and_all_together() {
    let codes: Vec<_> = unitcast_catalog::language_codes().collect();
    super::batches::run(&codes, 4, |batch| {
        for &code in batch {
            if code == "en" {
                check(&[code]);
            } else {
                check(&["en", code]);
            }
        }
    });
    check(&codes);
}
fn check(active: &[&str]) {
    let world = World::new(active);
    let language = world.c.language(active.last().unwrap()).unwrap();
    let own = language.name_of(
        "minute",
        UnitPlace::After(Some(&unitcast_number::integer(1))),
    );
    for (term, sign) in [
        ("1 min", " + "),
        (&format!("1 {own}"), " + "),
        ("8 oz", " + "),
        ("1 min", " - "),
    ] {
        linear(&world, |n| repeated(term, n, sign), true);
    }
    for count in [LONG / 4, LONG / 2, LONG] {
        work(&world, &repeated("5 m per min", count, " + "));
    }
}
