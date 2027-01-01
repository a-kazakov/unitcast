#![forbid(unsafe_code)]
use unitcast_parser::{Expr, Node, Span, UnitFactor};

#[test]
fn quotient_with_both_signs_is_measured_once() {
    let span = Span::default();
    let number = Node::number(unitcast_number::integer(1), span);
    let numerator = UnitFactor::new("pib", 1, span);
    let bottom = UnitFactor::new("wug", -1, span);
    let mixed = vec![numerator.clone(), bottom];
    let per = Node::new(Expr::PerUnit(Box::new(number.clone()), mixed.clone()), span);
    assert!(per.same_meaning(&per));
    let source = Node::new(
        Expr::Quantity(Box::new(number.clone()), vec![numerator.clone()]),
        span,
    );
    let ratio = Node::new(Expr::PerUnit(Box::new(source), mixed.clone()), span);
    let mut together = mixed;
    together.push(numerator);
    assert!(ratio.same_meaning(&Node::new(Expr::Quantity(Box::new(number), together), span)));
}
