//! Outside arithmetic must preserve the interpretation of each complete operand.
use super::{World, batches, rows, support};
use unitcast_catalog::language_codes;
use unitcast_number::integer;
use unitcast_parser::{Expr, Operator};

fn check(world: &World, code: &str, text: &str, failures: &mut Vec<String>) -> usize {
    let eval = world.eval();
    let original = world.parse(text);
    let wrapped = world.parse(&format!("({text}) / 2"));
    // Dates, temperatures and other quantities can forbid division.
    let Ok(outer) = wrapped else { return 0 };
    if eval.evaluate(&outer.tree).is_err() {
        return 0;
    }
    let Some(original) = original
        .ok()
        .filter(|parsed| eval.evaluate(&parsed.tree).is_ok())
    else {
        failures.push(format!(
            "{code} {text} failed alone, grouped as {}",
            world.print(&outer.tree, true)
        ));
        return 0;
    };
    if let Expr::Binary(Operator::Divide, inner, divisor) = &outer.tree.kind
        && matches!(&divisor.kind, Expr::Number(n, _) if n == &integer(2))
        && eval
            .with_lengths(inner)
            .same_meaning(&eval.with_lengths(&original.tree))
        && world.print(inner, true) == world.print(&original.tree, true)
    {
        return 1;
    }
    failures.push(format!(
        "{code} {text}: {} became {}",
        world.print(&original.tree, true),
        world.print(&outer.tree, true)
    ));
    0
}

#[test]
fn every_answer_keeps_its_reading_inside_a_quotient() {
    let english = World::new(&["en"]);
    let questions: Vec<_> = rows()
        .map(|row| row["query"].as_str().unwrap().to_owned())
        .collect();
    let mut reports = batches::run(&questions, 8, |batch| {
        let mut failures = vec![];
        let count: usize = batch
            .iter()
            .map(|q| check(&english, "en", q, &mut failures))
            .sum();
        (count, failures)
    });
    let languages: Vec<_> = language_codes().skip(1).collect();
    reports.extend(batches::run(&languages, 8, |batch| {
        let mut count = 0usize;
        let mut failures = vec![];
        for &code in batch {
            let mut world = World::new(&[code]);
            world.r = support::request(code);
            world.r.zone = "Europe/Luxembourg".to_owned();
            world.r.now = "2026-12-30T18:00:00Z".parse().unwrap();
            let lines =
                std::fs::read_to_string(format!("../data/corpus/languages/{code}.txt")).unwrap();
            for row in lines
                .lines()
                .map(str::trim)
                .filter(|r| !r.is_empty() && !r.starts_with('#'))
            {
                let (text, _) = row.split_once('|').unwrap();
                count += check(&world, code, text.trim(), &mut failures);
            }
        }
        (count, failures)
    }));
    let count: usize = reports.iter().map(|r| r.0).sum();
    let failures: Vec<_> = reports.into_iter().flat_map(|r| r.1).collect();
    assert!(
        failures.is_empty(),
        "{count} unchanged, {} differences\n{}",
        failures.len(),
        failures.join("\n")
    );
    // Rejecting every group cannot satisfy this test. Count only successful
    // divisions whose left operand retained the complete original reading.
    assert!(count >= 6000, "only {count} comparisons");
}
