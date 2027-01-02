use crate::{Constant, Fraction, Function, NamedZone, Operator, Reading, Span};
use std::collections::{BTreeMap, BTreeSet};
use std::sync::{
    Arc,
    atomic::{AtomicBool, Ordering},
};

#[derive(Clone, Debug, Default, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct Dimension(pub BTreeMap<String, Fraction>);

/// Everything grammar needs to distinguish units. Size is an ordinal rank.
#[derive(Clone, Debug, Default)]
pub struct CatalogUnit {
    pub id: String,
    pub dimension: Dimension,
    pub size_rank: i32,
    pub calendar_step: bool,
    pub angle_group: Option<usize>,
    pub rate: Option<RateShape>,
    pub standard: Option<String>,
    pub part: Option<String>,
    pub arbitrary_zero: bool,
    pub usual: Option<String>,
}

#[derive(Clone, Debug)]
pub struct RateShape {
    pub numerator: Dimension,
    pub denominator: Dimension,
    pub written: bool,
}

#[derive(Clone, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub struct UnitReading {
    pub factors: Vec<(String, i32)>,
    /// The number named by the word, written out in the parsed line.
    pub count: Fraction,
}

#[derive(Clone, Debug)]
pub struct UnitSpelling {
    pub text: String,
    pub reading: UnitReading,
    pub case_sensitive: bool,
    pub written_before: bool,
    pub written_after: bool,
    pub regions: Vec<String>,
    /// Derived punctuation variants follow established spellings.
    pub abbreviated: bool,
    /// The spelling combines a qualifier with a plain name.
    pub qualified: bool,
    pub unlikely: bool,
    /// Only offer this alternative if its case matches or there is no exact spelling.
    pub exact_alternative: bool,
    pub part: bool,
    pub name: bool,
    /// Accepted as an international alias, independently of local wording.
    pub international_alias: bool,
    /// A shared symbol outside this vocabulary's usual writing system.
    pub fallback: bool,
    pub language: Option<String>,
    pub singular: Option<Singular>,
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum Singular {
    Asked,
    Whole,
}

#[derive(Clone)]
pub struct ParserData {
    pub units: BTreeMap<String, CatalogUnit>,
    pub spellings: Vec<UnitSpelling>,
    pub clock: String,
    pub day: String,
    pub angles: Vec<String>,
    pub circular: String,
    pub languages: Vec<LanguageWords>,
    pub functions: Vec<FunctionName>,
    pub constants: Vec<ConstantName>,
    pub number_syntax: NumberSyntax,
    pub zones: Arc<dyn ZoneNames>,
    pub ignored_endings: Vec<String>,
}

#[derive(Clone, Debug, Default)]
pub struct LanguageWords {
    pub code: String,
    pub roles: Vec<RoleWord>,
    pub operators: Vec<OperatorWord>,
    pub power_suffixes: Vec<PowerWord>,
    pub power_prefixes: Vec<PowerWord>,
    pub functions: Vec<FunctionName>,
    pub number_words: Vec<NumberWord>,
    pub number_suffixes: Vec<NumberSuffix>,
    pub calendar: CalendarWords,
}

#[derive(Clone, Debug, Default)]
pub struct RoleWord {
    pub phrase: String,
    pub role: String,
    pub value: Option<i32>,
    pub case_sensitive: bool,
}
#[derive(Clone, Debug)]
pub struct OperatorWord {
    pub phrase: String,
    pub operator: Operator,
}
#[derive(Clone, Debug)]
pub struct PowerWord {
    pub phrase: String,
    pub exponent: i32,
}
#[derive(Clone, Debug)]
pub struct FunctionName {
    pub phrase: String,
    pub function: Function,
    pub last_argument: Option<Fraction>,
    pub indexed: bool,
    pub after: bool,
}
#[derive(Clone, Debug)]
pub struct ConstantName {
    pub phrase: String,
    pub constant: Constant,
    pub circular: bool,
}
#[derive(Clone, Debug)]
pub struct NumberWord {
    pub text: String,
    pub value: Fraction,
    pub kind: NumberWordKind,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq, PartialOrd, Ord, Hash)]
pub enum NumberWordKind {
    Unit,
    Ten,
    Hundred,
    Hundreds,
    Dozen,
    Scale,
    Myriad,
    Fraction,
}
#[derive(Clone, Debug)]
pub struct NumberSuffix {
    pub text: String,
    pub factor: Fraction,
    pub stands_alone: bool,
}
#[derive(Clone, Debug, Default)]
pub struct NumberSyntax {
    pub exponent_marks: Vec<char>,
    pub radix_prefixes: BTreeMap<char, u32>,
}
#[derive(Clone, Debug, Default)]
pub struct CalendarWords {
    /// The usual name of each month that has one, in their order.
    pub month_names: BTreeMap<i32, String>,
    pub months: BTreeMap<String, i32>,
    pub weekdays: BTreeMap<String, i32>,
}

pub trait ZoneNames: Send + Sync {
    fn meanings_of(&self, phrase: &str, languages: &[String]) -> Vec<NamedZone>;
    fn languages_of(&self, _phrase: &str) -> Vec<String> {
        Vec::new()
    }
    fn name_of(&self, zone: &str) -> NamedZone;
    fn text_of(&self, name: &str) -> String {
        name.to_owned()
    }
    fn is_beginning(&self, phrase: &str) -> bool;
    /// A place may be complete and still allow a following region.
    fn can_continue(&self, phrase: &str) -> bool {
        self.is_beginning(phrase) || !self.meanings_of(phrase, &[]).is_empty()
    }
}
pub trait ZoneResolver: Send + Sync {
    fn resolve(&self, id: &str) -> Option<jiff::tz::TimeZone>;
}

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum UnitPlace<'a> {
    After(Option<&'a Fraction>),
    Each,
    Alone,
}

pub struct TemporalWords<'a> {
    pub now: &'a str,
    pub at_zone: &'a str,
    pub date: &'a str,
    pub time: &'a str,
}

/// Text of the formula in the output language.
pub trait PrintedWords: Send + Sync {
    fn name_of(&self, id: &str, place: UnitPlace<'_>) -> String;
    fn text_of(&self, id: &str, place: UnitPlace<'_>) -> String {
        self.name_of(id, place)
    }
    fn length_of(&self, _id: &str) -> Option<String> {
        None
    }
    fn date(&self, year: i32, month: i32, day: i32) -> String;
    fn time(&self, digits: &str, before_noon: bool) -> String;
    fn moment(&self, date: &str, time: &str) -> String;
    fn percent(&self) -> &str;
    fn temporal(&self) -> TemporalWords<'_>;
    fn timestamp(&self) -> &str;
    fn number_base(&self) -> &str;
    fn roman_format(&self) -> Option<&str> {
        None
    }
    fn rational_format(&self) -> Option<&str> {
        None
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct LocaleData {
    pub region: String,
    pub decimal_separator: char,
    pub group_separator: Option<char>,
    pub date_order: DateOrder,
    pub hour24: bool,
    pub pairs: bool,
}
#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub enum DateOrder {
    MonthFirst,
    DayFirst,
    YearFirst,
}

/// The caller signals a deadline or a superseding edit. Once set,
/// cancellation applies to the entire query, including cloned inputs.
pub trait Cancellation: Send + Sync {
    fn cancelled(&self) -> bool;
}

impl Cancellation for AtomicBool {
    fn cancelled(&self) -> bool {
        self.load(Ordering::Relaxed)
    }
}

#[derive(Clone)]
pub struct Query {
    pub text: String,
    pub locale: LocaleData,
    pub now: jiff::Timestamp,
    pub zone: String,
    pub zones: Arc<dyn ZoneResolver>,
    pub choices: Vec<ReadingChoice>,
    pub preferred: BTreeMap<Reading, f64>,
    pub seen: Vec<ReadingChoice>,
    pub languages: BTreeMap<String, f64>,
    pub local: BTreeSet<Reading>,
    pub cancelled: Option<Arc<dyn Cancellation>>,
}
impl Query {
    pub fn is_cancelled(&self) -> bool {
        self.cancelled.as_ref().is_some_and(|flag| flag.cancelled())
    }

    pub(crate) fn check_cancelled(&self) -> Result<(), crate::ParseError> {
        if self.is_cancelled() {
            return Err(crate::ParseError {
                reason: crate::Reason::TooComplex,
                span: Span {
                    start: 0,
                    end: self.text.encode_utf16().count(),
                },
            });
        }
        Ok(())
    }
}

#[derive(Clone, Debug, PartialEq, Eq)]
pub struct ReadingChoice {
    pub span: Span,
    pub reading: Reading,
}
use std::ops::{Add, Mul, Neg};
use unitcast_number::{One, Zero};
impl Dimension {
    pub fn base(id: &str) -> Self {
        Self([(id.into(), Fraction::one())].into())
    }
    pub fn product(&self, other: &Self) -> Self {
        let mut result = self.0.clone();
        for (id, power) in &other.0 {
            let value = match result.get(id) {
                None => power.clone(),
                Some(previous) if previous.is_integer() && power.is_integer() => {
                    Fraction::from_integer(previous.numer().add(power.numer()))
                }
                Some(previous) => previous.add(power),
            };
            if value.is_zero() {
                result.remove(id);
            } else {
                result.insert(id.clone(), value);
            }
        }
        Self(result)
    }
    pub fn quotient(&self, other: &Self) -> Self {
        self.product(&other.inverse())
    }
    pub fn power(&self, by: &Fraction) -> Self {
        if by.is_zero() {
            return Self::default();
        }
        if by.is_one() {
            return self.clone();
        }
        if by.is_integer() && by.numer().magnitude().is_one() {
            return self.inverse();
        }
        Self(
            self.0
                .iter()
                .map(|(id, power)| (id.clone(), power.mul(by)))
                .collect(),
        )
    }
    pub fn inverse(&self) -> Self {
        Self(
            self.0
                .iter()
                .map(|(id, power)| (id.clone(), power.neg()))
                .collect(),
        )
    }
    pub fn is_none(&self) -> bool {
        self.0.is_empty()
    }
}

impl UnitReading {
    pub fn single(id: &str) -> Self {
        Self {
            factors: vec![(id.into(), 1)],
            count: Fraction::one(),
        }
    }
}

/// Initial uses decrease with the position in the data. An unlisted candidate
/// only has the uses supplied by the caller.
pub fn score(position: Option<usize>, uses: f64) -> f64 {
    uses + position.map_or(0., |p| 3. / (1. + p as f64))
}
