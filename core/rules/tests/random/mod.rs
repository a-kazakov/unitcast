//! The sequence is shared with the earlier JVM round-trip test, including
//! the draws for candidate phrases that are ultimately discarded.
use std::cell::Cell;
#[derive(Clone, Copy, PartialEq, Eq)]
enum Kind {
    Number,
    Percent,
    Stretch,
    Lapse,
    Worth,
    Rate,
    Moment,
}
use Kind::*;

pub struct Queries(Cell<u64>);
impl Default for Queries {
    fn default() -> Self {
        Self(Cell::new(20_261_229 ^ 0x5DEECE66D))
    }
}
impl Queries {
    fn pick<T, const N: usize>(&self, words: [T; N]) -> T {
        let next = self.0.get().wrapping_mul(0x5DEECE66D).wrapping_add(11) & ((1 << 48) - 1);
        self.0.set(next);
        let bits = next >> 17;
        let pos = if N.is_power_of_two() {
            ((bits * N as u64) >> 31) as usize
        } else {
            (bits % N as u64) as usize
        };
        words.into_iter().nth(pos).unwrap()
    }
    pub fn next(&mut self) -> String {
        let kind = self.pick([Number, Percent, Stretch, Lapse, Worth, Rate, Moment]);
        let value = self.value(kind, 4);
        if self.pick([true, false, false, false]) {
            let word = self.pick(["in", "to", "into", "→"]);
            let target = match kind {
                Number => self.pick(["%", "base 7", "dozenal"]),
                Percent => "%",
                Stretch => self.pick(["in", "bloops", "bloops + in", "blips bloops blorps"]),
                Lapse => self.pick(["zorklets", "1/zork", "zorks, zorklets and zorklings"]),
                Worth => self.pick(["froblings", "FRB froblings"]),
                Rate => self.pick(["FRB/zorklet", "FRB per zork", "FRB + froblings"]),
                Moment => self.pick(["far away", "unix", "middle+05:30"]),
            };
            format!("{value} {word} {target}")
        } else {
            value
        }
    }
    fn digits(&self) -> &str {
        self.pick(["0", "1", "7", "42", "0.5", "1.250", "3,600", ".75"])
    }
    fn sign(&self) -> &str {
        self.pick(["+", "-"])
    }
    fn leaf(&self, k: Kind) -> String {
        match k {
            Number => self
                .pick([
                    self.digits(),
                    self.digits(),
                    "½",
                    "2 1/3",
                    "3/4",
                    "pi",
                    "euler",
                    "tri",
                    "du sento",
                    "0x1f",
                    "7k",
                    "2e30",
                ])
                .into(),
            Percent => format!("{}%", self.digits()),
            Stretch => format!(
                "{} {}",
                self.digits(),
                self.pick(["blips", "bloops", "in", "blorp"])
            ),
            Lapse => self.pick([
                format!("{} zorks", self.digits()),
                format!("{} zorklets", self.digits()),
                "a zork".into(),
                "2 zorks 5 zorklets".into(),
                "1:20 zorks".into(),
            ]),
            Worth => self.pick([
                format!("¤{}", self.digits()),
                format!("{} FRB", self.digits()),
                "¤3M".into(),
                "2 gribble".into(),
            ]),
            Rate => self.pick([
                format!("¤{}/zork", self.digits()),
                format!("¤{} a zork", self.digits()),
                format!("{} FRB per zorklet", self.digits()),
            ]),
            Moment => self
                .pick([
                    "now",
                    "tomorrow",
                    "noon",
                    "15:20",
                    "Primo 5",
                    "next ven",
                    "Primo 5, 2027 at 3:15 late far away",
                ])
                .into(),
        }
    }
    fn group(&self, k: Kind, d: u8) -> String {
        let v = self.value(k, d);
        if self.pick([true, false, false]) {
            v
        } else {
            format!("({v})")
        }
    }
    fn amount(&self, k: Kind, d: u8) -> String {
        let value = self.group(k, d);
        let function = self.pick(["average", "maximum"]);
        self.pick([
            format!("{value} {} {}", self.sign(), self.value(k, d)),
            format!("{value} {} {}", self.sign(), self.leaf(Percent)),
            format!(
                "{value} {} {}",
                self.pick(["*", "/"]),
                self.group(Number, d)
            ),
            format!("{} * {value}", self.group(Number, d)),
            format!(
                "{} {} {value}",
                self.leaf(Percent),
                self.pick(["of", "off", "on", "more than", "less than"])
            ),
            format!("{function}({}, {})", self.value(k, d), self.value(k, d)),
            format!("-{value}"),
        ])
    }
    fn value(&self, k: Kind, depth: u8) -> String {
        if depth == 0 || self.pick([true, false, false, false, false]) {
            return self.leaf(k);
        }
        let d = depth - 1;
        match k {
            Number => {
                let number = self.group(Number, d);
                let function = self.pick(["squareroot", "sine", "maximum", "round"]);
                self.pick([
                    format!(
                        "{number} {} {}",
                        self.pick(["+", "-", "*", "/", "multiplied"]),
                        self.value(Number, d)
                    ),
                    format!("{number}{}", self.pick(["^2", "^-1", "^0.5", "^(1/2)"])),
                    format!("{number} {}", self.pick(["squared", "!", "²"])),
                    format!("-{}", self.value(Number, d)),
                    format!("{function}({})", self.value(Number, d)),
                    format!(
                        "minimum({}, {}) / {}",
                        self.value(Stretch, d),
                        self.value(Stretch, d),
                        self.leaf(Stretch)
                    ),
                    format!("{number} choose {}", self.group(Number, d)),
                    format!("{} / {}", self.group(Stretch, d), self.group(Stretch, d)),
                ])
            }
            Percent => format!("{} {} {}", self.value(k, d), self.sign(), self.leaf(k)),
            Moment => self.pick([
                format!(
                    "{} {} {}",
                    self.value(k, d),
                    self.sign(),
                    self.group(Lapse, d)
                ),
                format!(
                    "{} {} {}",
                    self.group(Lapse, d),
                    self.pick(["after", "before", "from"]),
                    self.group(k, d)
                ),
                format!("{} ago", self.leaf(Lapse)),
            ]),
            Lapse => {
                let a = self.group(Moment, d);
                let b = self.group(Moment, d);
                self.pick([
                    self.amount(k, d),
                    format!("{b} - {a}"),
                    format!("({a} to {b})"),
                    format!("(from {a} to {b})"),
                    format!("between {a} and {b}"),
                    format!("{} at {}", self.group(Worth, d), self.group(Rate, d)),
                ])
            }
            Worth => self.pick([
                self.amount(k, d),
                format!(
                    "{} {} {}",
                    self.group(Rate, d),
                    self.pick(["per", "for", "each"]),
                    self.leaf(Lapse)
                ),
                format!("{} at {}", self.group(Lapse, d), self.group(Rate, d)),
            ]),
            Stretch | Rate => self.amount(k, d),
        }
    }
}
