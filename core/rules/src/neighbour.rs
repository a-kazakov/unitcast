//! A leading divisor can introduce a product. Adjacent parts of a sum descend in size.
//! A trailing number can supply a smaller part or a fraction.
use unitcast_parser::{Production::*, *};

pub(super) fn rule() -> Rule {
    Rule::new("neighbour", &[])
        .bind(
            "",
            Implicit(row!(NEIGHBOUR, Left, |f|
                prefix: prefixed(f) => Multiply,
                descending: !prefixed(f) && f.descending => Join,
                subunit: !prefixed(f) && !f.descending && f.part_available && f.right_plain => Smaller,
                separate: !prefixed(f) && !f.descending && !(f.part_available && f.right_plain) => Skip,
            )),
        )
        .bind(
            "and",
            Infix(row!(NEIGHBOUR, Left, |f|
                fractional: f.right_fraction => FractionalPart,
                descending: !f.right_fraction && f.descending => Join,
                separate: !f.right_fraction && !f.descending => Skip,
            )),
        )
        .bind("and-half", PartSuffix)
}

fn prefixed(f: &Facts) -> bool {
    f.divisor_first && f.cancels
}
