#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects,clippy::unwrap_used)]

use unitcast_evaluator::{Evaluator,Evaluation,EvaluationError,Amount,PointInTime,Reason::*,factors,units_on_calendar};
use unitcast_parser::{Function,Constant,Node,Span,Operator::*,Operator,Expr,Target,UnitFactor,NamedZone};
use unitcast_catalog::{Catalog,BundledZones,key,factors_of};
use unitcast_number::{Scalar,decimal,Fraction,integer,ToPrimitive};
use std::sync::OnceLock;
use std::collections::BTreeMap;

const S:Span=Span{start:0,end:0};
fn here()->NamedZone{NamedZone{id:"America/Los_Angeles".into(),name:"Pacific".into()}}
fn there()->NamedZone{NamedZone{id:"Asia/Tokyo".into(),name:"Tokyo".into()}}
fn eval()->Evaluator<'static>{
    static C:OnceLock<Catalog>=OnceLock::new();
    static R:OnceLock<BTreeMap<String,Fraction>>=OnceLock::new();
    Evaluator::new(
        C.get_or_init(||Catalog::load().unwrap()),
        R.get_or_init(||[("EUR".to_owned(),decimal("0.8").unwrap())].into()),
        here(),&BundledZones)
}
fn num(s:&str)->Node{Node::number(decimal(s).unwrap(),S)}
fn pct(n:&str)->Node{Node::new(Expr::Percent(Box::new(num(n))),S)}
fn units(text:&str)->Vec<UnitFactor>{
    factors_of(text).unwrap().into_iter().map(|(id,power)|UnitFactor::new(&id,power,S)).collect()
}
fn q(input:&str)->Node{
    let (value,id)=input.split_once(' ').unwrap();
    Node::new(Expr::Quantity(Box::new(num(value)),units(id)),S)
}
fn op(op:Operator,left:Node,right:Node)->Node{Node::new(Expr::Binary(op,Box::new(left),Box::new(right)),S)}
fn neg(child:Node)->Node{Node::new(Expr::Negate(Box::new(child)),S)}
fn convert(from:Node,to:&str)->Node{target(from,Target::Unit(units(to)))}
fn target(from:Node,to:Target)->Node{Node::new(Expr::Convert(Box::new(from),to,false),S)}
fn call(f:Function,args:Vec<Node>)->Node{Node::new(Expr::Call(f,args,None),S)}
fn amount(tree:Node)->Amount{
    let result=eval().evaluate(&tree).unwrap();
    let Evaluation::Amount(a)=result else{panic!("{tree:?}")};a
}
fn same(expected:Node,actual:Node){
    let a=amount(expected);let b=amount(actual);
    assert_eq!(a.dimension,b.dimension);assert_eq!(a.value,b.value);
}

#[test]
fn errors_are_local_and_bounded(){
    let mut broken=op(Divide,num("0"),num("0"));
    broken.span=Span{start:4,end:9};
    let err=eval().evaluate(&op(Add,num("2"),op(Multiply,num("3"),broken))).unwrap_err();
    assert_eq!(err,EvaluationError{reason:Undefined,span:Span{start:4,end:9}});
    for tree in [num("1e-5000"),num("1e5000"),op(Power,num("9"),op(Power,num("9"),num("9"))),
      op(Power,num("0.5"),num("99999999999")),op(Power,num("10"),num("400.3")),op(Power,num("10"),num("-400.3")),
      op(Power,num("2"),num("20001")),op(Power,num("-2"),num("123456789")),op(Power,num("1.0000001"),num("1e12"))]{
        assert_eq!(eval().evaluate(&tree).unwrap_err().reason,TooLarge,"{tree:?}");
    }
    same(num("1"),op(Power,num("1"),num("99999999999")));
    let pi=Node::new(Expr::Constant(Constant::Pi),S);
    same(num("0"),op(Subtract,pi.clone(),pi.clone()));
    same(q("360 degree"),op(Multiply,op(Multiply,num("2"),pi),q("1 radian")));
}

#[test]
fn units_and_written_chains(){
    for written in [
        q("5 foot"),q("-5 celsius"),neg(q("5 foot")),op(Add,q("5 foot"),q("3 inch")),
        op(Add,op(Add,q("1 day"),q("2 hour")),q("3 minute")),q("60 mile/hour"),convert(q("5 foot"),"meter")
    ]{assert!(amount(written.clone()).is_written,"{written:?}");}
    for calculated in [num("5"),op(Add,q("5 kilometer"),q("3 kilometer")),op(Add,q("3 inch"),q("5 foot")),
        op(Add,q("1 kilogram"),q("3 pound")),op(Subtract,q("5 foot"),q("3 inch")),
        op(Add,q("5 foot"),op(Add,q("3 inch"),q("1 millimeter"))),op(Add,q("10 USD"),q("5 EUR")),op(Multiply,num("2"),q("5 foot"))
    ]{assert!(!amount(calculated.clone()).is_written,"{calculated:?}");}
    let parts=amount(op(Add,q("5 foot"),q("3 inch"))).parts;
    assert_eq!(parts[0].number,integer(5));
    assert_eq!(parts[1].unit,"inch");
    same(q("9.609344 kilometer"),op(Add,q("8 kilometer"),q("1 mile")));
    assert!(amount(op(Add,num("1"),num("2"))).source.is_none());
    assert!(amount(num("1")).target.is_none());
    same(num(".2"),pct("20"));
    assert_eq!(amount(op(Add,pct("10"),pct("20"))).source,Some(Target::Percent));
    assert_eq!(key(&amount(op(Multiply,pct("20"),q("80 USD"))).unit()),"USD");
}

#[test]
fn units_of_results(){
    for (expr,unit) in [
        (op(Add,q("8 kilometer"),q("1 mile")),"kilometer"),(op(Subtract,q("1 mile"),q("1 kilometer")),"mile"),
        (op(Multiply,q("5 mile"),num("2")),"mile"),(op(Multiply,num("2"),q("5 mile")),"mile"),(op(Divide,q("5 mile"),num("2")),"mile"),
        (op(Divide,num("1"),q("5 second")),"/second"),(op(Multiply,q("5 mile"),q("2 kilometer")),"mile^2"),
        (op(Multiply,q("14 USD/hour"),q("2 day")),"USD"),(op(Divide,q("240 mile"),q("60 mile/hour")),"hour"),
        (op(Divide,q("240 USD"),q("60 hour")),"USD/hour"),(op(Multiply,q("60 revolution/minute"),q("2 minute")),"revolution"),
        (op(Divide,q("60 revolution"),q("1 minute")),"revolution/minute"),(op(Divide,q("10 revolution"),q("5 meter")),"revolution/meter"),
        (op(Divide,q("360 degree"),q("60 revolution/minute")),"minute"),(op(Multiply,q("10 meter"),q("2 radian")),"meter"),
        (q("70 kilometer/second/megaparsec"),"kilometer/megaparsec/second"),
        (op(Power,q("3 meter"),num("2")),"meter^2"),(op(Power,q("9 foot^2"),num(".5")),"foot"),
        (op(Divide,q("1 meter"),num("0")),"meter")
    ]{assert_eq!(key(&amount(expr.clone()).unit()),unit,"{expr:?}");}
    let root=op(Power,q("9 foot"),num(".5"));
    assert_eq!(eval().evaluate(&root).unwrap_err().reason,OutOfDomain);
    let unknown=op(Multiply,root.clone(),root);
    same(q("9 foot"),unknown.clone());
    for expr in [unknown.clone(),op(Multiply,unknown.clone(),q("2 second")),op(Divide,q("2 second"),unknown.clone()),
         op(Divide,unknown,q("2 second")),op(Divide,q("5 mile"),q("2 kilometer")),op(Multiply,q("1 hertz"),q("3 second")),
         op(Power,q("9 foot"),num("0"))]{assert!(amount(expr).source.is_none());}
    same(q("9 meter^2"),op(Power,q("3 meter"),num("2")));
    assert!(amount(op(Divide,q("1 meter"),num("0"))).value.is_infinite());
}

#[test]
fn affine_scales(){
    let warm=q("20 celsius");
    same(q("25 celsius"),op(Add,warm.clone(),q("5 celsius")));
    same(q("15 celsius"),op(Subtract,warm.clone(),q("9 fahrenheit")));
    same(q("293.15 kelvin"),warm.clone());
    same(q("30 kelvin"),op(Multiply,q("10 kelvin"),num("3")));
    same(q("1 joule/celsius"),q("1 joule/kelvin"));
    for expr in [op(Multiply,warm.clone(),num("2")),op(Multiply,num("2"),warm.clone()),op(Divide,warm.clone(),num("2")),
        neg(warm.clone()),op(Power,warm.clone(),num("2")),q("-1 kelvin"),op(Subtract,warm.clone(),q("300 celsius"))]{
        assert_eq!(eval().evaluate(&expr).unwrap_err().reason,OutOfDomain,"{expr:?}");
    }
    let step=op(Multiply,q("5 celsius/hour"),q("3 hour"));
    same(q("15 celsius"),step.clone());
    same(q("30 celsius"),op(Multiply,step.clone(),num("2")));
    same(q("5 celsius"),op(Divide,step.clone(),num("3")));
    same(q("35 celsius"),op(Add,warm.clone(),step.clone()));
    same(q("35 celsius"),op(Add,step,warm));
}

#[test]
fn conversions_rates_and_turns(){
    same(q("12.5 USD"),q("10 EUR"));
    for expr in [q("10 GBP"),convert(q("10 EUR"),"GBP")]{assert_eq!(eval().evaluate(&expr).unwrap_err().reason,MissingRate);}
    same(q("1609.344 meter"),q("1 mile"));
    same(q("0.1 hour/kilometer"),convert(q("10 kilometer/hour"),"hour/kilometer"));
    assert!(amount(convert(q("0 mile/gallon"),"liter-per-100-km")).value.is_infinite());
    assert_eq!(amount(convert(q("1 mile"),"meter")).target,Some(Target::Unit(units("meter"))));
    for tree in [q("60 revolution/minute"),op(Divide,q("60 revolution"),q("1 minute")),
        op(Divide,q("1 minute"),q("60 revolution")),op(Divide,q("21600 degree"),q("1 minute"))]{
        same(q("1 hertz"),convert(tree,"hertz"));
    }
    same(q("90 beat/minute"),op(Add,q("60 beat/minute"),q("30 revolution/minute")));
    let watts=amount(op(Multiply,q("300 newton-meter"),q("3000 revolution/minute"))).value;
    assert_eq!(format!("{:.5}",watts.real().unwrap().to_f64().unwrap()),"94247.77961");
}

#[test]
fn functions_use_the_written_scale(){
    use Function::*;
    same(q("6 foot"),call(Round,vec![op(Add,q("5 foot"),q("7 inch"))]));
    same(q("20 celsius"),call(Floor,vec![q("20.7 celsius")]));
    same(pct("13"),call(Round,vec![pct("12.5")]));
    assert_eq!(key(&amount(call(Floor,vec![q("5.5 foot")])).unit()),"foot");
    same(q("0 celsius"),call(StandardDeviation,vec![q("20 celsius"),q("20 celsius")]));
    let slow=q("30 revolution/minute");
    let fast=q("1 hertz");
    same(q("60 revolution/minute"),call(Maximum,vec![slow.clone(),fast.clone()]));
    same(q("45 revolution/minute"),call(Average,vec![slow.clone(),fast.clone()]));
    same(q("0.75 hertz"),call(Average,vec![fast,slow]));
}

#[test]
fn exact_numbers_survive_conversion(){
    let e=eval();
    let as_unit=|expr:Node,to:&str|e.converted(&amount(expr),&factors(&units(to))).unwrap();
    for (expr,to,a,b) in [
        (q("20 fahrenheit"),"celsius",-20,3),(op(Add,q("20 celsius"),q("5 celsius")),"celsius",25,1),
        (q("3 second"),"hertz",1,3),(q("5 EUR"),"USD",25,4),(q("180 degree"),"revolution",1,2),
        (op(Add,q("0.25 revolution"),q("90 degree")),"revolution",1,2),
        (call(Function::ArcTangent,vec![num("1")]),"degree",45,1)
    ]{assert_eq!(as_unit(expr,to).exact_fraction(),Some(integer(a)/integer(b)));}
    assert_eq!(as_unit(q("0.5 revolution"),"radian").exact_form().unwrap().text,"π");
    assert_eq!(as_unit(call(Function::ArcTangent,vec![num("1")]),"radian").exact_form().unwrap().text,"π/4");
    assert_eq!(amount(call(Function::Sine,vec![q("30 degree")])).value.exact_fraction(),Some(decimal(".5").unwrap()));
    assert!(amount(call(Function::Average,vec![q("20 celsius"),q("30 celsius")])).value.exact().is_none());
    assert!(amount(q("5 decibel")).value.exact().is_none());
    let mut groups=BTreeMap::new();
    for u in &e.catalog.units{
        if !u.traits.logarithmic{groups.entry(&u.dimension).or_insert_with(Vec::new).push(&u.id);}
    }
    let mut count=0;
    for ids in groups.values(){
        for (from,to) in ids.iter().zip(ids.iter().cycle().skip(1)) {
            let Ok(Evaluation::Amount(a))=e.evaluate(&q(&format!("12.5 {from}")))else{continue};
            let Some(x)=e.converted(&a,&[(to.to_string(),1)])else{continue};
            let estimate=x.exact().unwrap().estimate().unwrap();
            let actual=x.real().unwrap().to_f64().unwrap();
            assert!((estimate-actual).abs()<=1e-12*actual.abs(),"{from} to {to}");
            count+=1;
        }
    }
    assert!(count>300);
}
