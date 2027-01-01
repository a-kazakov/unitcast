#![forbid(unsafe_code)]
#![allow(clippy::arithmetic_side_effects)]
use unitcast_number::{Precision::*, *};

const NUMBERS: NumberText = NumberText {
    decimal: '.',
    group: Some(','),
};

#[test]
fn precision_follows_what_the_number_counts() {
    for (precision, value, shown) in [
        (Plain, "1234567.891234", "1,234,567.891"),
        (Plain, "1e20", "100,000,000,000,000,000,000"),
        (Plain, "18446744073709551616", "18,446,744,073,709,551,616"),
        (Plain, "0.1", "0.1"),
        (Plain, "-0.5", "−0.5"),
        (Plain, "0", "0"),
        (Quantity, "26.8224", "26.8224"),
        (Quantity, "1.609344", "1.61"),
        (Quantity, "1609.344", "1,609.34"),
        (Quantity, "0.000123456789", "0.000123"),
        (Quantity, "0.05", "0.05"),
        (Quantity, "999.9999", "1,000"),
        (Money, "22", "22.00"),
        (Money, "1234.565", "1,234.57"),
        (Money, "0.1", "0.10"),
        (Money, "0.0012345", "0.00123"),
        (PreciousMoney, "0.000204342123", "0.000204342"),
        (PreciousMoney, "12.3456789", "12.3457"),
        (PreciousMoney, "1.5", "1.5"),
        (Quantity, "1.602176634e-19", "1.60218e-19"),
        (Quantity, "-9.99e29", "−9.99e29"),
        (Plain, "1e21", "1e21"),
        (Plain, "9.99999999999e-8", "1e-7"),
        (Plain, "1e-7", "0.0000001"),
        (Money, "1e25", "1e25"),
    ] {
        let written = NUMBERS.write(&decimal(value).unwrap(), precision, None);
        assert_eq!(written.text, shown, "{value}");
        assert_eq!(written.plain, shown.replace(',', "").replace('−', "-"));
        assert_eq!(written.value, decimal(&written.plain).unwrap().abs());
    }
    assert_eq!(
        NUMBERS.write(&(integer(2) / integer(3)), Plain, None).text,
        "0.6666666667"
    );
    assert_eq!(
        NUMBERS
            .write(
                &(integer(1801) / integer(1800)),
                Quantity,
                Some(&(integer(1) / integer(3600)))
            )
            .text,
        "1.0006"
    );
}

#[test]
fn bases_and_places() {
    for (a, b, base, result) in [
        (255, 1, 16, "ff"),
        (-5, 1, 2, "−101"),
        (1, 2, 2, "0.1"),
        (1, 10, 2, "0.000110011001"),
        (0, 1, 2, "0"),
        (1, 8192, 2, "0.0000000000001"),
    ] {
        assert_eq!(
            NUMBERS.digits(&(integer(a) / integer(b)), base).unwrap(),
            result
        );
    }
    for base in [0, 1, 37, u32::MAX] {
        assert!(NUMBERS.digits(&integer(1), base).is_err());
    }
    let value = decimal("1234567.5").unwrap();
    for (group, text) in [(Some('.'), "1.234.567,5"), (None, "1234567,5")] {
        let format = NumberText {
            decimal: ',',
            group,
        };
        assert_eq!(format.write(&value, Plain, None).text, text);
        assert_eq!(format.ungrouped(&value), "1234567,5");
    }
}

#[test]
fn signs_separators_and_copy_lengths() {
    let root = Function::SquareRoot.apply(&[2.into()]).unwrap();
    let copies = NUMBERS.precise(&root, &decimal("1.414213562").unwrap());
    assert_eq!(copies.len(), 2);
    assert_eq!(copies[0].text, "1.4142135624");
    assert!(copies[0].decimals);
    assert_eq!(copies[0].digits, 11);
    assert_eq!(copies[1].digits, 100);
    assert_eq!(copies[1].shown, "1.414213562373095…");
    let negative = NumberText {
        decimal: ',',
        group: Some('.'),
    }
    .precise(&root.negated(), &decimal("1.414213562").unwrap());
    assert_eq!(negative[0].text, "-1,4142135624");
    assert_eq!(negative[1].shown, "-1,414213562373095…");
    let small = Constant::E.value().pow(&(-50).into()).unwrap();
    let results = NUMBERS.precise(&small, &decimal("1.928749848e-22").unwrap());
    assert_eq!(results.len(), 1);
    assert_eq!(results[0].shown, "1.928749847963917…e-22");
    let third = Scalar::from(integer(1) / integer(3));
    assert_eq!(
        NUMBERS
            .precise(&third, &decimal(".3333333333").unwrap())
            .len(),
        1
    );
    assert!(NUMBERS.precise(&2.into(), &integer(2)).is_empty());
    assert_eq!(
        NUMBERS.precise(
            &Scalar::from(decimal("1.609344").unwrap()),
            &decimal("1.61").unwrap()
        )[0]
        .text,
        "1.609344"
    );
}

#[test]
fn precise_counts_terminate() {
    for (base, power) in [(2, 100), (2, 10001), (2, 16000), (3, 10000)] {
        let expected = BigInt::from(base).pow(power);
        let result = Scalar::from(base).pow(&i64::from(power).into()).unwrap();
        let copies = NUMBERS.precise(&result, &integer(1));
        assert_eq!(copies.len(), 1);
        assert_eq!(decimal(&copies[0].text).unwrap().to_integer(), expected);
        assert_eq!(copies[0].digits, expected.to_string().len());
    }
    let product = Scalar::from(100).factorial(1).unwrap();
    assert_eq!(NUMBERS.precise(&product, &integer(1))[0].digits, 134);
    for (base, power, digits) in [("1.1", 9000, 9373), ("1.5", 9999, 100)] {
        let result = Scalar::from(decimal(base).unwrap())
            .pow(&power.into())
            .unwrap();
        assert_eq!(
            NUMBERS.precise(&result, &integer(1)).last().unwrap().digits,
            digits
        );
    }
}

#[test]
fn long_plain_numbers_keep_all_the_digits_before_the_separator() {
    let value = integer(2) * (integer(8) / integer(3)).pow(40);
    assert_eq!(
        NUMBERS.write(&value, Plain, None).text,
        "218,665,006,083,828,236"
    );
}
