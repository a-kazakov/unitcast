#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects, clippy::unwrap_used)]
use std::collections::BTreeSet;
use unitcast_number::{Error::*, Function::*, *};

fn n(text: &str) -> Scalar {
    decimal(text).unwrap().into()
}
fn complex(re: i64, im: i64) -> Scalar {
    Scalar::complex(integer(re), integer(im))
}
fn apply(f: Function, x: Scalar) -> Scalar {
    f.apply(&[x]).unwrap()
}
fn angle(value: i64) -> Scalar {
    Scalar::scaled(integer(value) / integer(180), 1).unwrap()
}

fn close(value: Scalar, re: f64, im: f64) {
    let (a, b) = value.parts().unwrap();
    for (x, y) in [(a, re), (b, im)] {
        let num = x.to_f64().unwrap();
        assert!((num - y).abs() < 1e-12 * y.abs().max(1.0), "{num} ≠ {y}");
    }
}

#[test]
fn all_functions_have_values() {
    let mut tested = BTreeSet::new();
    for (f, args, expected) in [
        (SquareRoot, "16", "4"),
        (CubeRoot, "-27", "-3"),
        (AnyRoot, "-32 5", "-2"),
        (Power, "2 -1", "0.5"),
        (Factorial, "5", "120"),
        (Absolute, "-5", "5"),
        (Sign, "-5", "-1"),
        (Truncate, "-1.5", "-1"),
        (Floor, "-1.5", "-2"),
        (Ceiling, "-1.5", "-1"),
        (Round, "-2.5", "-3"),
        (Re, "2", "2"),
        (Im, "2", "0"),
        (Conjugate, "2", "2"),
        (Average, "1 2 6", "3"),
        (Median, "6 1 2", "2"),
        (Median, "6 1 2 3", "2.5"),
        (Sum, "1 2", "3"),
        (Minimum, "2 1", "1"),
        (Maximum, "1 2", "2"),
        (StandardDeviation, "1 2 3", "1"),
        (Variance, "1 2 6", "7"),
        (Hypotenuse, "2 3 6", "7"),
        (Modulo, "-7 3", "2"),
        (Modulo, "7 -3", "-2"),
        (NaturalLogarithm, "1", "0"),
        (Logarithm, "1024 2", "10"),
        (Exponential, "0", "1"),
        (ArcSine, "0", "0"),
        (ArcCosine, "1", "0"),
        (ArcTangent, "0", "0"),
        (ArcSecant, "1", "0"),
        (HyperbolicSine, "0", "0"),
        (HyperbolicCosine, "0", "1"),
        (HyperbolicTangent, "0", "0"),
        (HyperbolicCotangent, "100", "1"),
        (InverseHyperbolicSine, "0", "0"),
        (InverseHyperbolicCosine, "1", "0"),
        (InverseHyperbolicTangent, "0", "0"),
        (InverseHyperbolicCotangent, "1e15", "1e-15"),
        (GreatestCommonDivisor, "12 18", "6"),
        (LeastCommonMultiple, "4 6", "12"),
        (Combinations, "5 2", "10"),
        (Permutations, "5 2", "20"),
    ] {
        let input: Vec<_> = args.split_whitespace().map(n).collect();
        assert_eq!(f.apply(&input).unwrap(), n(expected), "{f:?} {args}");
        tested.insert(f);
    }
    for (f, degrees, result) in [
        (Sine, 180, "0"),
        (Cosine, 60, "0.5"),
        (Tangent, 45, "1"),
        (Cotangent, 90, "0"),
        (Secant, 60, "2"),
        (Cosecant, 30, "2"),
        (Sine, 1080, "0"),
        (Cosine, -3690, "0"),
        (Sine, 360000000030, "0.5"),
    ] {
        assert_eq!(apply(f, angle(degrees)), n(result));
        tested.insert(f);
    }
    for (f, x, result) in [
        (ArcCotangent, "-1", 135),
        (Argument, "-2", 180),
        (ArcCosecant, "2", 30),
    ] {
        assert_eq!(apply(f, n(x)), angle(result));
        tested.insert(f);
    }
    assert_eq!(tested.len(), Function::ALL.len());
    assert_eq!(apply(Tangent, angle(810)), Scalar::infinity(false));
}

#[test]
fn outside_the_domain() {
    for (f, args) in [
        (Logarithm, "2 1"),
        (Logarithm, "2 0"),
        (AnyRoot, "2 0"),
        (Factorial, "-1"),
        (Factorial, "1.5"),
        (Variance, "1"),
        (ArcSecant, "0.5"),
        (ArcCosecant, "0"),
        (InverseHyperbolicCosine, "0.5"),
        (ArcSine, "1.1"),
        (ArcCosine, "-1.1"),
        (GreatestCommonDivisor, "1.5 2"),
        (StandardDeviation, "1"),
        (Combinations, "-5 2"),
        (Power, "0 0"),
        (SquareRoot, ""),
        (Power, "1"),
    ] {
        let input: Vec<_> = args.split_whitespace().map(n).collect();
        assert_eq!(f.apply(&input), Err(OutOfDomain), "{f:?} {args}");
    }
    for f in [Round, Floor, Sign, Factorial] {
        assert_eq!(f.apply(&[Scalar::imaginary()]), Err(OutOfDomain));
    }
    for x in [n("2"), Scalar::infinity(false)] {
        assert_eq!(Maximum.apply(&[x, Scalar::imaginary()]), Err(OutOfDomain));
    }
}

#[test]
fn counting_is_bounded_by_steps() {
    for (value, step, product) in [
        (5, 1, 120),
        (0, 1, 1),
        (10, 2, 3840),
        (9, 2, 945),
        (0, 2, 1),
        (1, 2, 1),
        (10, 3, 280),
        (2, 5, 2),
    ] {
        assert_eq!(Scalar::from(value).factorial(step), Ok(product.into()));
    }
    for v in ["2.5", "-1"] {
        assert_eq!(n(v).factorial(2), Err(OutOfDomain));
    }
    assert_eq!(n("5").factorial(0), Err(OutOfDomain));
    assert_eq!(n("5000").factorial(1), Err(TooLarge));
    assert_eq!(n("7000").factorial(2), Err(TooLarge));
    for f in [Combinations, Permutations] {
        assert_eq!(f.apply(&[3.into(), 5.into()]), Ok(0.into()));
    }
    for (k, expected) in [(2, 499999500000), (999999, 1000000)] {
        assert_eq!(
            Combinations.apply(&[1000000.into(), k.into()]),
            Ok(expected.into())
        );
    }
    assert_eq!(
        Permutations.apply(&[1000000.into(), 5000.into()]),
        Err(TooLarge)
    );
}

#[test]
fn complex_arithmetic_is_exact() {
    let z = complex(3, 4);
    assert_eq!(z.mul(&complex(1, -2)), Ok(complex(11, -2)));
    assert_eq!(z.div(&complex(1, -2)), Ok(complex(-1, 2)));
    assert_eq!(apply(Absolute, z), 5.into());
    assert_eq!(n("1").div(&complex(0, 2)), complex(0, -1).div(&2.into()));
    assert_eq!(complex(1, 1).pow(&10.into()), Ok(complex(0, 32)));
    assert_eq!(
        complex(1, 1).pow(&(-1).into()),
        complex(1, -1).div(&2.into())
    );
    assert_eq!(apply(Factorial, complex(2, 0)), 2.into());
    let phase = Constant::Pi.value().mul(&Scalar::imaginary()).unwrap();
    let e = Constant::E.value();
    assert_eq!(e.pow(&phase).unwrap().add(&1.into()), Ok(0.into()));
    let quarter = e.pow(&phase.div(&4.into()).unwrap()).unwrap();
    assert_eq!(apply(Round, quarter.pow(&4.into()).unwrap()), (-1).into());
    let third = e.pow(&phase.div(&3.into()).unwrap()).unwrap();
    let minus_one = third.pow(&3.into()).unwrap();
    close(apply(SquareRoot, minus_one.clone()), 0., 1.);
    close(minus_one.pow(&n(".5")).unwrap(), 0., 1.);
    close(
        apply(NaturalLogarithm, minus_one.clone()),
        0.,
        std::f64::consts::PI,
    );
    close(apply(Argument, minus_one), std::f64::consts::PI, 0.);
}

#[test]
fn principal_values_and_scaled_directions() {
    let i = Scalar::imaginary();
    assert_eq!(apply(SquareRoot, (-4).into()), complex(0, 2));
    assert_eq!(n("-4").pow(&n("1.5")), Ok(complex(0, -8)));
    assert_eq!(apply(CubeRoot, (-8).into()), (-2).into());
    close(AnyRoot.apply(&[(-1).into(), 101.into()]).unwrap(), -1., 0.);
    close(
        AnyRoot.apply(&[(-8).into(), (-3).into()]).unwrap(),
        -0.5,
        0.,
    );
    close(
        n("-8").pow(&n("1").div(&3.into()).unwrap()).unwrap(),
        1.,
        3f64.sqrt(),
    );
    close(
        apply(NaturalLogarithm, (-1).into()),
        0.,
        std::f64::consts::PI,
    );
    close(i.pow(&i).unwrap(), 0.20787957635076193, 0.);
    let diagonal = std::f64::consts::FRAC_1_SQRT_2;
    close(apply(SquareRoot, i.clone()), diagonal, diagonal);
    close(apply(Sine, i.clone()), 0., 1f64.sinh());
    close(apply(Cosine, i.clone()), 1f64.cosh(), 0.);
    close(
        apply(Tangent, complex(1, 1)),
        0.2717525853195118,
        1.0839233273386946,
    );
    close(apply(HyperbolicSine, i.mul(&angle(90)).unwrap()), 0., 1.);
    close(apply(HyperbolicTangent, i), 0., 1f64.tan());
    close(
        apply(Argument, n("1e400").mul(&complex(1, 2)).unwrap()),
        1.1071487177940904,
        0.,
    );
    close(
        apply(Argument, n("1e-400").mul(&complex(-1, -2)).unwrap()),
        -2.0344439357957027,
        0.,
    );
    for f in [Sine, Cosecant, Cosine, Tangent] {
        assert_eq!(f.apply(&[complex(0, 1000)]), Err(TooLarge));
    }
}

#[test]
fn poles_limits_and_indeterminacy() {
    let inf = Scalar::infinity(false);
    let neg = inf.negated();
    let zero = n("0");
    for v in [
        inf.add(&1.into()),
        inf.mul(&2.into()),
        inf.div(&2.into()),
        inf.pow(&n("0.5")),
        n("2").pow(&inf),
        n("0.5").pow(&neg),
        CubeRoot.apply(std::slice::from_ref(&inf)),
        HyperbolicCosine.apply(std::slice::from_ref(&neg)),
        InverseHyperbolicTangent.apply(&[1.into()]),
        Maximum.apply(&[3.into(), inf.clone()]),
        zero.pow(&(-1).into()),
        n("-1").div(&zero),
    ] {
        assert_eq!(v.as_ref(), Ok(&inf));
    }
    for v in [
        n("1").div(&inf),
        inf.pow(&(-1).into()),
        n("0.5").pow(&inf),
        zero.pow(&n(".3")),
    ] {
        assert_eq!(v.as_ref(), Ok(&zero));
    }
    assert_eq!(neg.pow(&3.into()).unwrap(), neg);
    assert_eq!(apply(NaturalLogarithm, zero.clone()), neg);
    assert_eq!(apply(HyperbolicTangent, inf.clone()), 1.into());
    assert_eq!(apply(Sign, inf.clone()), 1.into());
    assert_eq!(apply(Sign, neg.clone()), (-1).into());
    for v in [
        zero.div(&zero),
        inf.sub(&inf),
        zero.mul(&inf),
        inf.div(&inf),
        inf.mul(&Scalar::imaginary()),
        n("1").pow(&inf),
        Sine.apply(&[inf]),
    ] {
        assert_eq!(v, Err(Undefined));
    }
    let near_pole = apply(
        Tangent,
        Scalar::scaled(decimal("89.9999").unwrap() / integer(180), 1).unwrap(),
    );
    assert_eq!(
        format!("{:.3}", near_pole.real().unwrap().to_f64().unwrap()),
        "572957.795"
    );
    assert_eq!(HyperbolicSine.apply(&[1000.into()]), Err(TooLarge));
}

#[test]
fn roots_and_long_powers() {
    assert_eq!(apply(SquareRoot, n(".25")), n(".5"));
    let root = apply(SquareRoot, n("2"));
    assert_eq!(
        (root.real().unwrap() * decimal("1e29").unwrap())
            .to_integer()
            .to_string(),
        "141421356237309504880168872420"
    );
    assert_eq!(n("8").pow(&n("2").div(&3.into()).unwrap()), Ok(4.into()));
    assert!(
        (root.mul(&root).unwrap().real().unwrap() - integer(2)).abs() < decimal("1e-30").unwrap()
    );
    close(apply(Exponential, n("100")), 2.68811714181614e43, 0.);
    close(
        n("1.000001").pow(&n("1000000")).unwrap(),
        2.71828046931938,
        0.,
    );
    close(
        n("-1.000001").pow(&n("-1000001")).unwrap(),
        -0.3678792572316,
        0.,
    );
    close(apply(Exponential, n("-40.3")), 3.147e-18, 0.);
    for exp in [-400, 400] {
        assert_eq!(
            Logarithm.apply(&[n(&format!("1e{exp}")), 10.into()]),
            Ok(exp.into())
        );
    }
    assert_eq!(n("2").pow(&n("1e100")), Err(TooLarge));
}

#[test]
fn products_and_quotients_are_reduced_with_positive_denominators() {
    let large = BigInt::from(10).pow(1200);
    let values = [
        integer(0),
        integer(1),
        integer(-1),
        Fraction::new(21.into(), 10.into()),
        Fraction::new((-35).into(), 18.into()),
        Fraction::new(large.clone(), 21.into()),
        Fraction::new((-7).into(), large),
    ];
    for a in &values {
        for b in &values {
            assert_eq!(product(a, b).into_raw(), (a * b).into_raw());
            assert_eq!(
                quotient(a, b).map(Fraction::into_raw),
                a.checked_div(b).map(Fraction::into_raw)
            );
        }
    }
}
