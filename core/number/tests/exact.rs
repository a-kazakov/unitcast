#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects, clippy::unwrap_used)]
use unitcast_number::{Function::*, *};
fn unary(f: Function, n: Scalar) -> Scalar {
    f.apply(&[n]).unwrap()
}
fn ratio(a: i64, b: i64) -> Scalar {
    (integer(a) / integer(b)).into()
}
fn angle(a: i64, b: i64) -> Scalar {
    Scalar::scaled(integer(a) / integer(b), 1).unwrap()
}
fn root(n: i64) -> Scalar {
    unary(SquareRoot, n.into())
}

#[test]
fn short_forms() {
    let pi = Constant::Pi.value();
    let e = Constant::E.value();
    for (value, text) in [
        (unary(Cosine, angle(1, 6)), "√3/2"),
        (unary(Sine, angle(1, 4)), "√2/2"),
        (unary(Tangent, angle(1, 3)), "√3"),
        (root(8), "2√2"),
        (ratio(1, 3).add(&ratio(1, 2)).unwrap(), "5/6"),
        (unary(ArcTangent, 1.into()), "π/4"),
        (unary(ArcCosine, ratio(1, 2)), "π/3"),
        (unary(Cosine, angle(1, 6)).negated(), "−√3/2"),
        (Scalar::from(1).div(&root(2)).unwrap(), "√2/2"),
        (unary(CubeRoot, 16.into()), "2∛2"),
        (unary(SquareRoot, root(8)), "∜8"),
        (Constant::Tau.value().div(&2.into()).unwrap(), "π"),
        (pi.pow(&2.into()).unwrap().div(&3.into()).unwrap(), "π²/3"),
        (unary(ArcCosine, ratio(-1, 2)), "2π/3"),
        (Constant::Phi.value().pow(&2.into()).unwrap(), "(3 + √5)/2"),
        (unary(Sine, angle(1, 10)), "(√5 − 1)/4"),
        (unary(Cosine, angle(1, 12)), "(√6 + √2)/4"),
        (unary(Tangent, angle(1, 12)), "2 − √3"),
        (
            unary(ArcSine, ratio(1, 2)).add(&1.into()).unwrap(),
            "1 + π/6",
        ),
        (ratio(2, 3).add(&angle(1, 2)).unwrap(), "2/3 + π/2"),
        (e.add(&e).unwrap(), "2e"),
        (unary(Exponential, 2.into()), "e²"),
        (pi.mul(&e).unwrap().mul(&6.into()).unwrap(), "6πe"),
        (pi.pow(&2.into()).unwrap().mul(&root(8)).unwrap(), "2π²√2"),
        (
            ratio(440, 1)
                .div(&Scalar::from(2).pow(&ratio(9, 12)).unwrap())
                .unwrap(),
            "220∜2",
        ),
        (ratio(1, 3).add(&root(8)).unwrap(), "1/3 + 2√2"),
        (angle(5, 36), "5π/36"),
        (angle(100, 1), "100π"),
        (ratio(11, 12), "11/12"),
        (ratio(10, 3), "10/3"),
        (ratio(1, 64), "1/64"),
    ] {
        assert_eq!(
            value.exact_form().map(|f| f.text),
            Some(text.to_owned()),
            "{text}"
        );
    }
    assert_eq!(root(8).exact_form().unwrap().symbols, ["2", "2", "√"]);
}

#[test]
fn long_or_unknown_forms_are_omitted() {
    let sine = unary(Sine, 1.into());
    let pi = Constant::Pi.value();
    for value in [
        sine.clone(),
        sine.sub(&sine).unwrap().add(&ratio(1, 3)).unwrap(),
        unary(NaturalLogarithm, 2.into()),
        unary(SquareRoot, Constant::E.value()),
        unary(SquareRoot, pi.clone()),
        unary(SquareRoot, (-1).into()),
        Scalar::from(2).pow(&root(2)).unwrap(),
        Scalar::from(1).div(&0.into()).unwrap(),
        unary(Tangent, angle(1, 2)),
        Scalar::from(decimal("0.8660254038").unwrap()),
        ratio(20, 3),
        ratio(22, 7),
        ratio(5, 127),
        angle(37, 180),
        root(77).mul(&13.into()).unwrap(),
        root(2).add(&root(3)).unwrap().add(&root(5)).unwrap(),
        Scalar::from(2).pow(&ratio(1, 5)).unwrap(),
        pi.pow(&4.into()).unwrap(),
        ratio(1, 1).div(&pi).unwrap(),
        Scalar::from(2).pow(&ratio(1, 1000)).unwrap(),
        Scalar::from(2)
            .pow(&ratio(3333333333, 10000000000))
            .unwrap(),
    ] {
        assert!(value.exact_form().is_none(), "{value:?}");
    }
}

#[test]
fn exact_operations_and_inverse_functions() {
    let radical = root(12);
    let sum = radical.add(&ratio(1, 3)).unwrap();
    for v in [
        radical.clone(),
        sum.clone(),
        sum.mul(&sum).unwrap(),
        Scalar::from(1).div(&sum).unwrap(),
        sum.pow(&3.into()).unwrap(),
        radical.pow(&(-1).into()).unwrap(),
        sum.negated().sub(&radical).unwrap(),
        ratio(3, 4).pow(&ratio(3, 2)).unwrap(),
        unary(CubeRoot, (-16).into()),
        Hypotenuse.apply(&[1.into(), 2.into()]).unwrap(),
        StandardDeviation
            .apply(&[1.into(), 2.into(), 4.into()])
            .unwrap(),
        Average.apply(&[1.into(), radical.clone()]).unwrap(),
    ] {
        assert!(v.exact().is_some(), "{v:?}");
    }
    assert_eq!(
        radical.mul(&radical).unwrap().exact_fraction(),
        Some(integer(12))
    );
    assert_eq!(
        radical
            .sub(&root(3).mul(&2.into()).unwrap())
            .unwrap()
            .exact_fraction(),
        Some(integer(0))
    );
    for f in [
        ArcSine,
        ArcCosine,
        ArcTangent,
        ArcCotangent,
        ArcSecant,
        ArcCosecant,
    ] {
        let mut found = 0;
        for i in 0..=4 {
            for k in [-2, -1, 1, 2] {
                let value = root(i).div(&k.into()).unwrap();
                if let Ok(result) = f.apply(&[value])
                    && result.exact().is_some()
                {
                    assert!(matches_digits(&result), "{f:?} {i} {k}");
                    found += 1;
                }
            }
        }
        assert!(found >= 3, "{f:?}");
    }
    let mut found = 0;
    for step in -150..=150 {
        for f in [Sine, Cosine, Tangent, Cotangent, Secant, Cosecant] {
            let result = unary(f, angle(step, 60));
            if result.exact().is_some() {
                assert!(matches_digits(&result), "{step} {f:?}");
                found += 1;
            }
        }
    }
    assert!(found > 300);
}

#[test]
fn both_parts_of_a_complex_number_stay_exact() {
    let i = Scalar::imaginary();
    let z = root(2).add(&i.div(&3.into()).unwrap()).unwrap();
    let turn = i.mul(&angle(1, 3)).unwrap();
    for v in [
        z.clone(),
        z.negated(),
        z.sub(&i).unwrap(),
        z.mul(&z).unwrap(),
        Scalar::from(1).div(&z).unwrap(),
        z.pow(&3.into()).unwrap(),
        z.pow(&(-2).into()).unwrap(),
        root(-5),
        unary(Exponential, turn.clone()),
        Constant::E.value().pow(&turn).unwrap(),
        Constant::E
            .value()
            .pow(&turn.add(&2.into()).unwrap())
            .unwrap(),
    ] {
        assert!(matches_digits(&unary(Re, v.clone())), "{v:?}");
        assert!(matches_digits(&unary(Im, v.clone())), "{v:?}");
        assert!(v.exact().is_none(), "{v:?}");
    }
    assert!(matches_digits(&unary(Absolute, z)));
    assert_eq!(
        root(-5).mul(&root(-5)).unwrap().exact_fraction(),
        Some(integer(-5))
    );
}

fn matches_digits(value: &Scalar) -> bool {
    let estimate = value.exact().unwrap().estimate().unwrap();
    let actual = value.real().unwrap().to_f64().unwrap();
    (estimate - actual).abs() < 1e-9 * estimate.abs().max(1.)
}
