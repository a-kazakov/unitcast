//! Canonical subtractive notation, with no overbars or repetitions above three.
pub const POSSIBLE: std::ops::RangeInclusive<u32> = 1..=3999;

const DIGITS: [(u32, &str); 13] = [
    (1000, "M"),
    (900, "CM"),
    (500, "D"),
    (400, "CD"),
    (100, "C"),
    (90, "XC"),
    (50, "L"),
    (40, "XL"),
    (10, "X"),
    (9, "IX"),
    (5, "V"),
    (4, "IV"),
    (1, "I"),
];

pub fn encode(mut n: u32) -> Option<String> {
    if !POSSIBLE.contains(&n) {
        return None;
    }
    let mut text = String::new();
    for (amount, letters) in DIGITS {
        while let Some(rest) = n.checked_sub(amount) {
            text.push_str(letters);
            n = rest;
        }
    }
    Some(text)
}

pub fn decode(text: &str) -> Option<u32> {
    if text.is_empty() || text.len() > 15 {
        return None;
    }
    let mut n = 0u32;
    let mut rest = text;
    for (amount, letters) in DIGITS {
        while let Some(tail) = rest.strip_prefix(letters) {
            n = n.checked_add(amount)?;
            rest = tail;
        }
    }
    (rest.is_empty() && encode(n).as_deref() == Some(text)).then_some(n)
}
