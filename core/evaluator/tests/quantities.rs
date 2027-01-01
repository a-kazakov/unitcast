#![forbid(unsafe_code)]
#![allow(clippy::panic)]
#![allow(clippy::arithmetic_side_effects, clippy::unwrap_used)]

use std::collections::BTreeMap;
use std::sync::OnceLock;
use unitcast_catalog::{BundledZones, Catalog, factors_of, key};
use unitcast_evaluator::{
    Amount, Evaluation, EvaluationError, Evaluator, PointInTime, Reason::*, factors,
    units_on_calendar,
};
use unitcast_number::{Fraction, ToPrimitive, decimal, integer};
use unitcast_parser::{
    Constant, Expr, Function, NamedZone, Node, Operator, Operator::*, Span, Target, UnitFactor,
};

const S: Span = Span { start: 0, end: 0 };
fn here() -> NamedZone {
    NamedZone {
        source: None,
        id: "America/Los_Angeles".into(),
        name: "Pacific".into(),
    }
}
fn there() -> NamedZone {
    NamedZone {
        source: None,
        id: "Asia/Tokyo".into(),
        name: "Tokyo".into(),
    }
}
fn eval() -> Evaluator<'static> {
    static C: OnceLock<Catalog> = OnceLock::new();
    static R: OnceLock<BTreeMap<String, Fraction>> = OnceLock::new();
    Evaluator::new(
        C.get_or_init(|| Catalog::load().unwrap()),
        R.get_or_init(|| [("EUR".to_owned(), decimal("0.8").unwrap())].into()),
        here(),
        &BundledZones,
    )
}
fn num(s: &str) -> Node {
    Node::number(decimal(s).unwrap(), S)
}
fn pct(n: &str) -> Node {
    Node::new(Expr::Percent(Box::new(num(n))), S)
}
fn units(text: &str) -> Vec<UnitFactor> {
    factors_of(text)
        .unwrap()
        .into_iter()
        .map(|(id, power)| UnitFactor::new(&id, power, S))
        .collect()
}
fn q(input: &str) -> Node {
    let (value, id) = input.split_once(' ').unwrap();
    Node::new(Expr::Quantity(Box::new(num(value)), units(id)), S)
}
fn op(op: Operator, left: Node, right: Node) -> Node {
    Node::new(Expr::Binary(op, Box::new(left), Box::new(right)), S)
}
fn neg(child: Node) -> Node {
    Node::new(Expr::Negate(Box::new(child)), S)
}
fn convert(from: Node, to: &str) -> Node {
    target(from, Target::Unit(units(to)))
}
fn target(from: Node, to: Target) -> Node {
    Node::new(Expr::Convert(Box::new(from), to, false), S)
}
fn call(f: Function, args: Vec<Node>) -> Node {
    Node::new(Expr::Call(f, args, None), S)
}
fn amount(tree: Node) -> Amount {
    let result = eval().evaluate(&tree).unwrap();
    let Evaluation::Amount(a) = result else {
        panic!("{tree:?}")
    };
    a
}
fn same(expected: Node, actual: Node) {
    let a = amount(expected);
    let b = amount(actual);
    assert_eq!(a.dimension, b.dimension);
    assert_eq!(a.value, b.value);
}

#[test]
fn notation_limits_apply_at_the_conversion_even_inside_a_larger_expression() {
    let roman = Target::Roman(String::new());
    let fraction = Target::Rational(String::new());
    for n in ["1", "3999"] {
        same(num(n), target(num(n), roman.clone()));
    }
    for n in ["-0.000001", "1.5", "1000001"] {
        same(num(n), target(num(n), fraction.clone()));
    }
    let span = Span { start: 4, end: 25 };
    for mut term in [
        target(num("0"), roman.clone()),
        target(num("2.5"), roman.clone()),
        target(num("4000"), roman),
        target(op(Divide, num("1"), num("1000001")), fraction),
    ] {
        term.span = span;
        let tree = op(Add, num("2"), term);
        let error = eval().evaluate(&tree).unwrap_err();
        assert_eq!(
            error,
            EvaluationError {
                reason: OutOfDomain,
                span
            }
        );
    }
}

#[test]
fn errors_are_local_and_bounded() {
    let mut broken = op(Divide, num("0"), num("0"));
    broken.span = Span { start: 4, end: 9 };
    let err = eval()
        .evaluate(&op(Add, num("2"), op(Multiply, num("3"), broken)))
        .unwrap_err();
    assert_eq!(
        err,
        EvaluationError {
            reason: Undefined,
            span: Span { start: 4, end: 9 }
        }
    );
    for tree in [
        num("1e-5000"),
        num("1e5000"),
        op(Power, num("9"), op(Power, num("9"), num("9"))),
        op(Power, num("0.5"), num("99999999999")),
        op(Power, num("10"), num("400.3")),
        op(Power, num("10"), num("-400.3")),
        op(Power, num("2"), num("20001")),
        op(Power, num("-2"), num("123456789")),
        op(Power, num("1.0000001"), num("1e12")),
    ] {
        assert_eq!(
            eval().evaluate(&tree).unwrap_err().reason,
            TooLarge,
            "{tree:?}"
        );
    }
    same(num("1"), op(Power, num("1"), num("99999999999")));
    let pi = Node::new(Expr::Constant(Constant::Pi), S);
    same(num("0"), op(Subtract, pi.clone(), pi.clone()));
    same(
        q("360 degree"),
        op(Multiply, op(Multiply, num("2"), pi), q("1 radian")),
    );
}

#[test]
fn units_and_written_chains() {
    for written in [
        q("5 foot"),
        q("-5 celsius"),
        neg(q("5 foot")),
        op(Add, q("5 foot"), q("3 inch")),
        op(Add, op(Add, q("1 day"), q("2 hour")), q("3 minute")),
        q("60 mile/hour"),
        convert(q("5 foot"), "meter"),
    ] {
        assert!(amount(written.clone()).is_written, "{written:?}");
    }
    for calculated in [
        num("5"),
        op(Add, q("5 kilometer"), q("3 kilometer")),
        op(Add, q("3 inch"), q("5 foot")),
        op(Add, q("1 kilogram"), q("3 pound")),
        op(Subtract, q("5 foot"), q("3 inch")),
        op(Add, q("5 foot"), op(Add, q("3 inch"), q("1 millimeter"))),
        op(Add, q("10 USD"), q("5 EUR")),
        op(Multiply, num("2"), q("5 foot")),
    ] {
        assert!(!amount(calculated.clone()).is_written, "{calculated:?}");
    }
    let parts = amount(op(Add, q("5 foot"), q("3 inch"))).parts;
    assert_eq!(parts[0].number, integer(5));
    assert_eq!(parts[1].unit, "inch");
    same(
        q("9.609344 kilometer"),
        op(Add, q("8 kilometer"), q("1 mile")),
    );
    assert!(amount(op(Add, num("1"), num("2"))).source.is_none());
    assert!(amount(num("1")).target.is_none());
    same(num(".2"), pct("20"));
    assert_eq!(
        amount(op(Add, pct("10"), pct("20"))).source,
        Some(Target::Percent)
    );
    assert_eq!(
        key(&amount(op(Multiply, pct("20"), q("80 USD"))).unit()),
        "USD"
    );
}

#[test]
fn units_of_results() {
    for (expr, unit) in [
        (op(Add, q("8 kilometer"), q("1 mile")), "kilometer"),
        (op(Subtract, q("1 mile"), q("1 kilometer")), "mile"),
        (op(Multiply, q("5 mile"), num("2")), "mile"),
        (op(Multiply, num("2"), q("5 mile")), "mile"),
        (op(Divide, q("5 mile"), num("2")), "mile"),
        (op(Divide, num("1"), q("5 second")), "/second"),
        (op(Multiply, q("5 mile"), q("2 kilometer")), "mile^2"),
        (op(Multiply, q("14 USD/hour"), q("2 day")), "USD"),
        (op(Divide, q("240 mile"), q("60 mile/hour")), "hour"),
        (op(Divide, q("240 USD"), q("60 hour")), "USD/hour"),
        (
            op(Multiply, q("60 revolution/minute"), q("2 minute")),
            "revolution",
        ),
        (
            op(Divide, q("60 revolution"), q("1 minute")),
            "revolution/minute",
        ),
        (
            op(Divide, q("10 revolution"), q("5 meter")),
            "revolution/meter",
        ),
        (
            op(Divide, q("360 degree"), q("60 revolution/minute")),
            "minute",
        ),
        (op(Multiply, q("10 meter"), q("2 radian")), "meter"),
        (
            q("70 kilometer/second/megaparsec"),
            "kilometer/megaparsec/second",
        ),
        (op(Power, q("3 meter"), num("2")), "meter^2"),
        (op(Power, q("9 foot^2"), num(".5")), "foot"),
        (op(Divide, q("1 meter"), num("0")), "meter"),
    ] {
        assert_eq!(key(&amount(expr.clone()).unit()), unit, "{expr:?}");
    }
    let root = op(Power, q("9 foot"), num(".5"));
    assert_eq!(eval().evaluate(&root).unwrap_err().reason, OutOfDomain);
    let unknown = op(Multiply, root.clone(), root);
    assert_eq!(
        amount(unknown.clone()).value.exact_fraction(),
        amount(q("9 foot")).value.exact_fraction()
    );
    let exact_root = op(Power, q("9 meter"), num("0.5"));
    same(q("9 meter"), op(Multiply, exact_root.clone(), exact_root));
    for expr in [
        unknown.clone(),
        op(Multiply, unknown.clone(), q("2 second")),
        op(Divide, q("2 second"), unknown.clone()),
        op(Divide, unknown, q("2 second")),
        op(Divide, q("5 mile"), q("2 kilometer")),
        op(Multiply, q("1 hertz"), q("3 second")),
        op(Power, q("9 foot"), num("0")),
    ] {
        assert!(amount(expr).source.is_none());
    }
    same(q("9 meter^2"), op(Power, q("3 meter"), num("2")));
    assert!(
        amount(op(Divide, q("1 meter"), num("0")))
            .value
            .is_infinite()
    );
}

#[test]
fn affine_scales() {
    let warm = q("20 celsius");
    same(q("25 celsius"), op(Add, warm.clone(), q("5 celsius")));
    same(
        q("15 celsius"),
        op(Subtract, warm.clone(), q("9 fahrenheit")),
    );
    same(q("293.15 kelvin"), warm.clone());
    same(q("30 kelvin"), op(Multiply, q("10 kelvin"), num("3")));
    same(q("1 joule/celsius"), q("1 joule/kelvin"));
    for expr in [
        op(Multiply, warm.clone(), num("2")),
        op(Multiply, num("2"), warm.clone()),
        op(Divide, warm.clone(), num("2")),
        neg(warm.clone()),
        op(Power, warm.clone(), num("2")),
        q("-1 kelvin"),
        op(Subtract, warm.clone(), q("300 celsius")),
    ] {
        assert_eq!(
            eval().evaluate(&expr).unwrap_err().reason,
            OutOfDomain,
            "{expr:?}"
        );
    }
    let step = op(Multiply, q("5 celsius/hour"), q("3 hour"));
    same(q("15 celsius"), step.clone());
    same(q("30 celsius"), op(Multiply, step.clone(), num("2")));
    same(q("5 celsius"), op(Divide, step.clone(), num("3")));
    same(q("35 celsius"), op(Add, warm.clone(), step.clone()));
    same(q("35 celsius"), op(Add, step, warm));
}

#[test]
fn conversions_rates_and_turns() {
    same(q("12.5 USD"), q("10 EUR"));
    for expr in [q("10 GBP"), convert(q("10 EUR"), "GBP")] {
        assert_eq!(eval().evaluate(&expr).unwrap_err().reason, MissingRate);
    }
    same(q("1609.344 meter"), q("1 mile"));
    same(
        q("0.1 hour/kilometer"),
        convert(q("10 kilometer/hour"), "hour/kilometer"),
    );
    assert!(
        amount(convert(q("0 mile/gallon"), "liter-per-100-km"))
            .value
            .is_infinite()
    );
    assert_eq!(
        amount(convert(q("1 mile"), "meter")).target,
        Some(Target::Unit(units("meter")))
    );
    for tree in [
        q("60 revolution/minute"),
        op(Divide, q("60 revolution"), q("1 minute")),
        op(Divide, q("1 minute"), q("60 revolution")),
        op(Divide, q("21600 degree"), q("1 minute")),
    ] {
        same(q("1 hertz"), convert(tree, "hertz"));
    }
    same(
        q("90 beat/minute"),
        op(Add, q("60 beat/minute"), q("30 revolution/minute")),
    );
    let watts = amount(op(
        Multiply,
        q("300 newton-meter"),
        q("3000 revolution/minute"),
    ))
    .value;
    assert_eq!(
        format!("{:.5}", watts.real().unwrap().to_f64().unwrap()),
        "94247.77961"
    );
}

#[test]
fn functions_use_the_written_scale() {
    use Function::*;
    same(
        q("6 foot"),
        call(Round, vec![op(Add, q("5 foot"), q("7 inch"))]),
    );
    same(q("20 celsius"), call(Floor, vec![q("20.7 celsius")]));
    same(pct("13"), call(Round, vec![pct("12.5")]));
    assert_eq!(
        key(&amount(call(Floor, vec![q("5.5 foot")])).unit()),
        "foot"
    );
    same(
        q("0 celsius"),
        call(StandardDeviation, vec![q("20 celsius"), q("20 celsius")]),
    );
    let slow = q("30 revolution/minute");
    let fast = q("1 hertz");
    same(
        q("60 revolution/minute"),
        call(Maximum, vec![slow.clone(), fast.clone()]),
    );
    same(
        q("45 revolution/minute"),
        call(Average, vec![slow.clone(), fast.clone()]),
    );
    same(q("0.75 hertz"), call(Average, vec![fast, slow]));
}

#[test]
fn exact_numbers_survive_conversion() {
    let e = eval();
    let as_unit = |expr: Node, to: &str| e.converted(&amount(expr), &factors(&units(to))).unwrap();
    for (expr, to, a, b) in [
        (q("20 fahrenheit"), "celsius", -20, 3),
        (op(Add, q("20 celsius"), q("5 celsius")), "celsius", 25, 1),
        (q("3 second"), "hertz", 1, 3),
        (q("5 EUR"), "USD", 25, 4),
        (q("180 degree"), "revolution", 1, 2),
        (
            op(Add, q("0.25 revolution"), q("90 degree")),
            "revolution",
            1,
            2,
        ),
        (call(Function::ArcTangent, vec![num("1")]), "degree", 45, 1),
    ] {
        assert_eq!(
            as_unit(expr, to).exact_fraction(),
            Some(integer(a) / integer(b))
        );
    }
    assert_eq!(
        as_unit(q("0.5 revolution"), "radian")
            .exact_form()
            .unwrap()
            .text,
        "π"
    );
    assert_eq!(
        as_unit(call(Function::ArcTangent, vec![num("1")]), "radian")
            .exact_form()
            .unwrap()
            .text,
        "π/4"
    );
    assert_eq!(
        amount(call(Function::Sine, vec![q("30 degree")]))
            .value
            .exact_fraction(),
        Some(decimal(".5").unwrap())
    );
    assert!(
        amount(call(
            Function::Average,
            vec![q("20 celsius"), q("30 celsius")]
        ))
        .value
        .exact()
        .is_none()
    );
    assert!(amount(q("5 decibel")).value.exact().is_none());
    let mut groups = BTreeMap::new();
    for u in &e.catalog.units {
        if !u.traits.logarithmic {
            groups
                .entry(&u.dimension)
                .or_insert_with(Vec::new)
                .push(&u.id);
        }
    }
    let mut count = 0;
    for ids in groups.values() {
        for (from, to) in ids.iter().zip(ids.iter().cycle().skip(1)) {
            let Ok(Evaluation::Amount(a)) = e.evaluate(&q(&format!("12.5 {from}"))) else {
                continue;
            };
            let Some(x) = e.converted(&a, &[(to.to_string(), 1)]) else {
                continue;
            };
            let estimate = x.exact().unwrap().estimate().unwrap();
            let actual = x.real().unwrap().to_f64().unwrap();
            assert!(
                (estimate - actual).abs() <= 1e-12 * actual.abs(),
                "{from} to {to}"
            );
            count += 1;
        }
    }
    assert!(count > 300);
}

fn date(text: &str) -> Node {
    Node::new(Expr::Date(text.parse().unwrap()), S)
}
fn time(text: &str) -> Node {
    Node::new(Expr::Time(text.parse().unwrap(), None), S)
}
fn moment(text: &str) -> Node {
    Node::new(Expr::Moment(text.parse().unwrap(), here()), S)
}
fn unix(number: Node) -> Node {
    Node::new(Expr::Timestamp(Box::new(number)), S)
}
fn point(expr: Node) -> PointInTime {
    let Evaluation::PointInTime(p) = eval().evaluate(&expr).unwrap() else {
        panic!("{expr:?}")
    };
    p
}

#[test]
fn calendar_order_and_month_ends() {
    for (expr, expected) in [
        (op(Add, date("2027-01-31"), q("1 month")), "2027-02-28"),
        (op(Add, date("2028-01-31"), q("1 month")), "2028-02-29"),
        (op(Add, date("2024-02-29"), q("2 year")), "2026-02-28"),
        (
            op(Add, date("2027-01-31"), op(Add, q("1 month"), q("1 month"))),
            "2027-03-31",
        ),
        (op(Subtract, date("2026-12-31"), q("1 month")), "2026-11-30"),
        (
            op(
                Add,
                date("2027-01-31"),
                op(Multiply, num("2"), q("1 month")),
            ),
            "2027-03-31",
        ),
    ] {
        assert_eq!(point(expr).at.date().to_string(), expected);
    }
    let d = date("2027-01-31");
    assert!(point(op(Add, d.clone(), q("1 week"))).is_day);
    assert!(!point(op(Add, d, q("1 hour"))).is_day);
    assert!(!point(op(Add, moment("2027-01-31T00:00"), q("1 day"))).is_day);
}

#[test]
fn clock_transitions_and_written_times() {
    let before = moment("2027-03-13T12:00");
    let gap = moment("2027-03-14T02:30");
    for (expr, expected) in [
        (op(Add, before.clone(), q("1 day")), "2027-03-14T12:00"),
        (op(Add, before.clone(), q("24 hour")), "2027-03-14T13:00"),
        (op(Add, before, q("0.5 day")), "2027-03-14T00:00"),
        (
            op(Add, date("2027-06-01"), q("0.5 month")),
            "2027-06-16T00:00",
        ),
        (gap.clone(), "2027-03-14T03:30"),
        (unix(num("1700000000")), "2023-11-14T14:13:20"),
        (unix(num("-0.5")), "1969-12-31T15:59:59"),
    ] {
        assert_eq!(
            point(expr).at.datetime(),
            expected.parse::<jiff::civil::DateTime>().unwrap()
        );
    }
    let repeated = point(moment("2027-11-07T01:30"));
    assert_eq!(repeated.at.offset().seconds(), -25200);
    let noon = moment("2027-01-31T12:00");
    assert_eq!(point(noon.clone()).written_as, Some(Target::Zone(here())));
    assert_eq!(
        point(date("2027-01-31")).written_as,
        Some(Target::Zone(here()))
    );
    assert_eq!(point(unix(num("0"))).written_as, Some(Target::Timestamp));
    for expr in [
        gap,
        op(Add, noon.clone(), q("1 hour")),
        unix(op(Multiply, num("6"), num("10"))),
    ] {
        assert!(point(expr).written_as.is_none());
    }
    let away = point(target(noon.clone(), Target::Zone(there())));
    assert_eq!(
        away.at.datetime(),
        "2027-02-01T05:00".parse::<jiff::civil::DateTime>().unwrap()
    );
    assert_eq!(away.at.offset().seconds(), 32400);
    assert_eq!(away.zone, there());
    let timestamp = point(target(noon.clone(), Target::Timestamp));
    assert_eq!(timestamp.at, point(noon).at);
    assert_eq!(timestamp.target, Some(Target::Timestamp));
}

#[test]
fn differences_and_calendar_bounds() {
    let a = date("2027-03-01");
    let b = date("2027-04-01");
    let c = moment("2027-04-01T00:00");
    for (end, result, source) in [(b, "31 day", "day"), (c, "743 hour", "hour")] {
        let diff = op(Subtract, end, a.clone());
        same(q(result), diff.clone());
        assert_eq!(key(&amount(diff).unit()), source);
    }
    let foreign = Node::new(
        Expr::Moment("2027-04-01T00:00".parse().unwrap(), there()),
        S,
    );
    same(
        q("-17 hour"),
        op(Subtract, foreign, moment("2027-04-01T01:00")),
    );
    let diff = op(Subtract, time("06:00"), time("22:00"));
    same(q("-16 hour"), diff.clone());
    assert_eq!(
        point(op(Add, date("2027-01-02"), diff)).at.datetime(),
        "2027-01-01T08:00".parse::<jiff::civil::DateTime>().unwrap()
    );
    let inf = Node::new(Expr::Constant(Constant::Infinity), S);
    for expr in [
        op(Add, a.clone(), q("8000 year")),
        op(Subtract, a.clone(), q("2027 year")),
        op(Add, a.clone(), q("1e30 day")),
        op(Add, a.clone(), q("1e12 day")),
        unix(num("1e15")),
        unix(num("1e30")),
        op(Add, a, op(Multiply, q("1 day"), inf)),
    ] {
        assert_eq!(eval().evaluate(&expr).unwrap_err().reason, OutOfDomain);
    }
}

#[test]
fn stated_lengths_follow_calendar_context() {
    let e = eval();
    for (input, expected) in [
        (q("3 month"), op(Multiply, num("3"), q("30 day"))),
        (q("1 year"), q("365 day")),
        (q("1 year-366"), q("366 day")),
        (q("2 decade"), op(Multiply, num("2"), q("3650 day"))),
        (q("1 century"), q("36500 day")),
        (
            op(Multiply, q("2.5 USD/hour"), q("1 year")),
            op(Multiply, q("2.5 USD/hour"), q("365 day")),
        ),
        (op(Divide, q("5 meter"), q("1 year")), q("5 meter/year")),
    ] {
        let stated = e.with_lengths(&input);
        assert!(stated.same_meaning(&expected), "{input:?} -> {stated:?}");
        same(input, stated);
    }
    let Expr::Quantity(_, positive) = e.with_lengths(&q("1 month")).kind else {
        panic!()
    };
    assert!(positive.first().unwrap().stated);
    let mut expression = q("30 day");
    expression.span = Span { start: 10, end: 17 };
    let Expr::Quantity(_, rate) = e.with_lengths(&op(Divide, q("1200 USD"), expression)).kind
    else {
        panic!()
    };
    assert_eq!(rate.last().unwrap().span, Span { start: 10, end: 17 });
    let Expr::Quantity(_, rate) = e.with_lengths(&q("20 EUR/month")).kind else {
        panic!()
    };
    assert!(rate.last().unwrap().stated);
    let Expr::Convert(_, Target::Unit(target), _) =
        e.with_lengths(&convert(q("1000 day"), "month")).kind
    else {
        panic!()
    };
    assert!(target.first().unwrap().stated);
    let d = date("2027-01-31");
    for tree in [
        op(Add, d.clone(), q("1 month")),
        op(Subtract, d.clone(), q("2 year")),
        num("5"),
        q("5 week"),
        convert(q("5 mile/hour"), "kilometer/hour"),
        pct("5"),
    ] {
        assert_eq!(tree, e.with_lengths(&tree));
    }
    let fractional = op(Add, d.clone(), q("1.5 month"));
    let stated = e.with_lengths(&fractional);
    assert!(stated.same_meaning(&op(Add, d, op(Add, q("1 month"), q("15 day")))));
    assert_eq!(point(fractional.clone()).at, point(stated).at);
    assert_eq!(units_on_calendar(&fractional)[0].id, "month");
}

#[test]
fn a_divisor_that_names_a_length_is_a_unit() {
    let sum = op(Add, q("20 EUR"), q("10 USD"));
    let per = |id: &str| Node::new(Expr::PerUnit(Box::new(sum.clone()), units(id)), S);
    let e = eval();
    assert!(
        e.with_lengths(&op(Divide, sum.clone(), q("1 year")))
            .same_meaning(&per("/year"))
    );
    assert!(
        e.with_lengths(&op(Divide, sum.clone(), q("2 year")))
            .same_meaning(&op(
                Divide,
                sum.clone(),
                op(Multiply, num("2"), q("365 day"))
            ))
    );
    same(q("35 USD/day"), per("/day"));
    assert_eq!(key(&amount(per("/day")).unit()), "EUR/day");
    for tree in [
        op(Multiply, q("20 EUR/month"), q("3 month")),
        op(
            Multiply,
            q("5 meter/year^2"),
            op(Power, q("1 year"), num("2")),
        ),
        op(Divide, sum, q("1 year")),
        op(
            Multiply,
            call(Function::SquareRoot, vec![num("2")]),
            q("1 month"),
        ),
    ] {
        same(tree.clone(), e.with_lengths(&tree));
    }
}

#[test]
fn flat_sums_and_large_operands_use_separate_limits() {
    let sum = (1..500).fold(num("1"), |left, _| op(Add, left, num("1")));
    assert_eq!(amount(sum).value.real(), Some(&integer(500)));
    let end = (0..300).fold(moment("2026-12-29T09:00"), |when, _| {
        op(Add, when, q("1 minute"))
    });
    assert_eq!(point(end).at.datetime().to_string(), "2026-12-29T14:00:00");
    for text in ["9".repeat(19_000), "1e99999".to_owned()] {
        assert_eq!(eval().evaluate(&num(&text)).unwrap_err().reason, TooLarge);
    }
}

#[test]
fn a_local_day_starts_at_midnight_but_a_date_is_the_same_everywhere() {
    let noon = moment("2027-01-01T12:00");
    let tokyo = Target::Day(Some(there()));
    let there = point(target(noon.clone(), tokyo.clone()));
    assert!(there.is_day);
    assert_eq!(there.zone.name, "Tokyo");
    assert_eq!(there.at.datetime().to_string(), "2027-01-02T00:00:00");
    assert_eq!(there.at.offset().seconds(), 9 * 3600);
    let local = point(target(noon, Target::Day(None)));
    let unchanged = point(target(date("2027-01-01"), tokyo));
    for p in [local, unchanged] {
        assert!(p.is_day);
        assert_eq!(p.at.datetime().to_string(), "2027-01-01T00:00:00");
    }
}
