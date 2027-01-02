#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects, clippy::unwrap_used)]
use unitcast_number::{Function::*, *};
fn n(s: &str) -> Scalar {
    decimal(s).unwrap().into()
}
fn unary(f: Function, v: Scalar) -> Scalar {
    f.apply(&[v]).unwrap()
}
const FORMAT: NumberText = NumberText {
    decimal: '.',
    group: None,
};

fn precise(style: NumberText, number: &Scalar, shown: &Fraction) -> Vec<PreciseCopy> {
    let numbers = [(number.clone(), shown.clone())];
    style.precise(&numbers).into_iter().flatten().collect()
}

#[test]
fn machine_and_extended_functions_agree() {
    fn compare(x: &Scalar) {
        let actual = x.real().unwrap();
        let long = x.extended(40).unwrap();
        assert!(
            (actual - &long).abs() <= (long.abs() + integer(1)) * decimal("1e-13").unwrap(),
            "{actual} {long}"
        );
    }
    for text in [
        "0", "1e-9", "0.1", "0.5", "0.9999", "1", "1.4", "1.6", "3.1", "4.8", "6.3", "30",
    ] {
        for x in [n(text), n(text).negated()] {
            for f in [
                Sine,
                Cosine,
                Exponential,
                ArcSine,
                ArcCosine,
                ArcTangent,
                ArcCotangent,
                HyperbolicSine,
                HyperbolicCosine,
                HyperbolicTangent,
                InverseHyperbolicSine,
                InverseHyperbolicCosine,
                InverseHyperbolicTangent,
            ] {
                match f.apply(std::slice::from_ref(&x)) {
                    Ok(result) if result.real().is_some() => compare(&result),
                    _ => assert!(matches!(
                        f,
                        ArcSine | ArcCosine | InverseHyperbolicCosine | InverseHyperbolicTangent
                    )),
                }
            }
        }
    }
    for text in [
        "1e-4000", "1e-9", "0.5", "0.99999", "1", "1.00001", "1.5", "2.9", "1000", "7e4000",
    ] {
        compare(&unary(NaturalLogarithm, n(text)));
    }
    let sides = ["-3", "-1", "-.001", "0", ".001", "1", "3"];
    for x in sides {
        for y in sides {
            if (x, y) != ("0", "0") {
                compare(&unary(
                    Argument,
                    Scalar::complex(decimal(x).unwrap(), decimal(y).unwrap()),
                ));
            }
        }
    }
    for (degrees, expected) in [(30, ".5"), (180, "0")] {
        let a = Scalar::scaled(integer(degrees) / integer(180), 1).unwrap();
        assert_eq!(
            unary(Sine, a).extended(40).unwrap(),
            decimal(expected).unwrap()
        );
    }
    assert_eq!(
        unary(ArcTangent, 1.into())
            .div(&Scalar::scaled(integer(1) / integer(180), 1).unwrap())
            .unwrap()
            .extended(40)
            .unwrap(),
        integer(45)
    );
}

#[test]
fn logarithms_exponentials_and_tangents_keep_the_last_copied_digit() {
    let angle = Scalar::scaled(integer(35) / integer(180), 1).unwrap();
    for (value, expected) in [
        (
            Constant::E.value().pow(&n("2.5")).unwrap(),
            "12.18249396070347343807017595116796618318276779006316131156039834183818512614331441006025552300629579",
        ),
        (
            unary(Exponential, n("-2.5")),
            "0.08208499862389879516952867446715980783780412101543664884575841051522475688041097130975157152123646591",
        ),
        (
            unary(NaturalLogarithm, n("5")),
            "1.609437912434100374600759333226187639525601354268517721912647891474178987707657764630133878093179611",
        ),
        (
            unary(Tangent, angle.negated()),
            "-0.7002075382097097794585227194448326518528580445678428692205681498555475933270092552885316493190475883",
        ),
    ] {
        assert_eq!(
            precise(FORMAT, &value, &integer(0)).last().unwrap().text,
            expected
        );
    }
}

#[test]
fn powers_of_e_keep_the_sign_and_integer_powers_multiply_exactly() {
    let e = Constant::E.value();
    for x in [n("2.5"), n("-2.5")] {
        let direct = unary(Exponential, x.clone());
        let power = e.pow(&x).unwrap();
        assert_eq!(power, direct);
        assert_eq!(power.extended(100).unwrap(), direct.extended(100).unwrap());
        assert!(e.negated().pow(&x).unwrap().real().is_none());
    }
    let product = e.mul(&e).unwrap();
    assert_eq!(
        e.pow(&2.into()).unwrap().extended(100).unwrap(),
        product.extended(100).unwrap()
    );
}

#[test]
fn cancellations_preserve_a_hundred_digits() {
    let one = Scalar::from(1);
    let examples = [
        (
            unary(Exponential, n("1e-400"))
                .sub(&one)
                .unwrap()
                .mul(&n("1e400"))
                .unwrap(),
            "2",
        ),
        (unary(Sine, n("1e-500")).mul(&n("1e500")).unwrap(), "2"),
        (
            one.sub(&unary(Cosine, n("1e-200")))
                .unwrap()
                .mul(&n("1e400"))
                .unwrap(),
            "1.5",
        ),
        (
            unary(NaturalLogarithm, one.add(&n("1e-400")).unwrap())
                .mul(&n("1e400"))
                .unwrap(),
            "2",
        ),
        (
            unary(SquareRoot, one.add(&n("1e-400")).unwrap())
                .sub(&one)
                .unwrap()
                .mul(&n("1e400"))
                .unwrap(),
            "1.5",
        ),
    ];
    for (value, expected) in examples {
        let result = value.add(&one).unwrap();
        assert_eq!(
            precise(FORMAT, &result, &integer(1)).last().unwrap().text,
            expected
        );
    }
    let x = one.sub(&unary(Cosine, n("1e-10"))).unwrap();
    assert_eq!(
        precise(FORMAT, &x, &integer(0)).last().unwrap().text,
        "4.999999999999999999995833333333333333333334722222222222222222221974206349206349206349233906525573192e-21"
    );
    assert_eq!(
        precise(FORMAT, &unary(Sine, n("1e500")), &integer(0))
            .last()
            .unwrap()
            .text,
        "0.3110269309079002804763710993365273128573915204961931308804339521774037964059907873242509256226320273"
    );
}

#[test]
fn no_uncertain_jump_is_copied() {
    let log = |v: i64| Logarithm.apply(&[v.into(), 10.into()]).unwrap();
    let unsure = log(16).div(&log(2)).unwrap();
    let radical = unary(SquareRoot, 2.into());
    for (f, operand, expected) in [
        (Floor, unsure.clone(), 4),
        (Ceiling, unsure.clone(), 4),
        (Round, unsure.add(&n(".5")).unwrap(), 5),
        (Sign, unsure.sub(&4.into()).unwrap(), 0),
    ] {
        let result = unary(f, operand);
        assert_eq!(result, expected.into());
        assert!(precise(FORMAT, &result.add(&radical).unwrap(), &integer(0)).is_empty());
    }
    let remainder = Modulo.apply(&[unsure, 2.into()]).unwrap();
    assert!(remainder.is_zero());
    assert!(precise(FORMAT, &remainder.add(&radical).unwrap(), &integer(0)).is_empty());
    let exact = radical.mul(&unary(SquareRoot, 8.into())).unwrap();
    for operand in [
        unary(Ceiling, exact),
        unary(Floor, 4.into()),
        unary(Ceiling, unary(SquareRoot, 10.into())),
        unary(Round, n("3.5")),
    ] {
        assert_eq!(operand, 4.into());
        assert!(!precise(FORMAT, &operand.mul(&radical).unwrap(), &integer(0)).is_empty());
    }
}

#[test]
fn small_exact_differences_do_decide_jumps() {
    let tiny = unary(Cosine, n("1e-10"));
    assert!(tiny.rounded(&integer(1)));
    assert!(
        !unary(SquareRoot, 2.into())
            .pow(&2.into())
            .unwrap()
            .rounded(&integer(2))
    );
    assert_eq!(unary(Sign, n("1").sub(&tiny).unwrap()), 1.into());
    assert_eq!(unary(Floor, tiny), 0.into());
    for exp in ["1e-100", "1e-400"] {
        assert_eq!(unary(Ceiling, n("1").add(&n(exp)).unwrap()), 2.into());
    }
    assert_eq!(
        unary(Sign, Constant::E.value().pow(&(-50).into()).unwrap()),
        1.into()
    );
    assert_eq!(
        unary(Ceiling, n("1e40").pow(&n("1e-20")).unwrap()),
        2.into()
    );
    assert_eq!(
        unary(
            Ceiling,
            n("1").add(&n("1e-20")).unwrap().pow(&150.into()).unwrap()
        ),
        2.into()
    );
}

#[test]
fn real_results_keep_precision_after_complex_or_infinite_steps() {
    let i = Scalar::imaginary();
    let half_turn = Constant::Pi.value().div(&2.into()).unwrap();
    let cases = [
        (
            i.pow(&i).unwrap(),
            "0.2078795763507619085469556198349787700338778416317696080751358830554198772854821397886002778654260353",
        ),
        (
            unary(Cosine, i),
            "1.543080634815243778477905620757061682601529112365863704737402214710769063049223698964264726435543036",
        ),
        (
            unary(ArcTangent, Scalar::infinity(false)),
            "1.570796326794896619231321691639751442098584699687552910487472296153908203143104499314017412671058534",
        ),
    ];
    for (value, digits) in cases {
        let copy = precise(FORMAT, &value, &integer(0));
        assert_eq!(copy.last().map(|c| c.text.as_str()), Some(digits));
    }
    assert_eq!(
        unary(ArcTangent, Scalar::infinity(true))
            .extended(120)
            .unwrap(),
        half_turn.negated().extended(120).unwrap()
    );
    let z = Scalar::complex(integer(5), integer(-4));
    assert_eq!(
        unary(Re, z.pow(&3.into()).unwrap()).extended(120).unwrap(),
        integer(-115)
    );
}

#[test]
fn angles_on_the_negative_real_axis_keep_the_principal_logarithm() {
    let third_turn = Scalar::imaginary()
        .mul(&Constant::Pi.value())
        .unwrap()
        .div(&3.into())
        .unwrap();
    let z = unary(Exponential, third_turn).pow(&3.into()).unwrap();
    let a = unary(SquareRoot, (-2).into())
        .div(&unary(NaturalLogarithm, z))
        .unwrap()
        .cleaned();
    assert_eq!(
        precise(FORMAT, &a, &integer(0))
            .last()
            .map(|c| c.text.as_str()),
        Some(
            "0.4501581580785530347775995955033702913322870749776103127857187356157293653595231724990413888770411705"
        )
    );
}
