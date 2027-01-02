use super::Rates;
use jiff::Timestamp;
use std::collections::BTreeSet;
use std::sync::Arc;
use unitcast_catalog::BundledZones;
use unitcast_history::{Entry, Pick, Scores};
use unitcast_parser::{LocaleData, ParsedLine, Span, ZoneResolver};

#[derive(Clone)]
pub struct Request {
    pub now: Timestamp,
    pub zone: String,
    pub zones: Arc<dyn ZoneResolver>,
    pub rates: Arc<Rates>,
    /// A platform can stop an expired or superseded request without affecting the reader.
    pub cancelled: Option<Arc<dyn unitcast_parser::Cancellation>>,
    pub locale: LocaleData,
    pub count: usize,
    /// Whether the response has the buttons. They take a third of its time.
    pub buttons: bool,
    pub picks: Vec<Pick>,
    pub favourites: Scores,
    pub languages: Scores,
    pub local: BTreeSet<String>,
}

impl Request {
    pub fn new(
        locale: LocaleData,
        now: Timestamp,
        zone: &str,
        rates: impl Into<Arc<Rates>>,
    ) -> Self {
        Self {
            locale,
            now,
            zone: zone.into(),
            zones: Arc::new(BundledZones),
            rates: rates.into(),
            cancelled: None,
            count: 24,
            buttons: true,
            picks: vec![],
            favourites: Scores::default(),
            languages: Scores::default(),
            local: BTreeSet::new(),
        }
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Reason {
    UnknownWord,
    InvalidNumber,
    MissingOperator,
    Incomplete,
    Syntax,
    IncompatibleUnits,
    TooComplex,
    Undefined,
    OutOfDomain,
    TooLarge,
    MissingRate,
    InvalidContext,
    Internal,
}
impl Reason {
    pub fn code(self) -> &'static str {
        match self {
            Self::UnknownWord => "unknown_word",
            Self::InvalidNumber => "invalid_number",
            Self::MissingOperator => "missing_operator",
            Self::Incomplete => "incomplete",
            Self::Syntax => "syntax",
            Self::IncompatibleUnits => "incompatible_units",
            Self::TooComplex => "too_complex",
            Self::Undefined => "undefined",
            Self::OutOfDomain => "out_of_domain",
            Self::TooLarge => "too_large",
            Self::MissingRate => "missing_rate",
            Self::InvalidContext => "invalid_context",
            Self::Internal => "internal",
        }
    }
}
impl From<unitcast_parser::Reason> for Reason {
    fn from(reason: unitcast_parser::Reason) -> Self {
        use unitcast_parser::Reason::*;
        match reason {
            UnknownWord => Self::UnknownWord,
            InvalidNumber => Self::InvalidNumber,
            MissingOperator => Self::MissingOperator,
            Incomplete => Self::Incomplete,
            Syntax => Self::Syntax,
            IncompatibleUnits => Self::IncompatibleUnits,
            TooComplex => Self::TooComplex,
        }
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Error {
    pub reason: Reason,
    pub span: Span,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct UnitWord {
    pub key: String,
    pub text: String,
}
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct NamedReading {
    pub reading: String,
    pub name: String,
}
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Menu {
    pub span: Span,
    pub selected: String,
    pub options: Vec<NamedReading>,
}

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Kind {
    Quantity,
    Combined,
    Number,
    Percent,
    Digits,
    LocalTime,
    Date,
    Time,
    FromNow,
    Unix,
}
#[derive(Debug, Clone, Copy, PartialEq, Eq)]
pub enum Way {
    Number,
    Exact,
    WithUnits,
    Formatted,
    Iso,
    IsoUtc,
    Unix,
    Decimals,
    Precise,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct AnswerCopy {
    pub way: Way,
    pub text: String,
    pub shown: String,
    pub digits: usize,
}
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct ExactAnswer {
    pub number: String,
    pub unit: String,
    pub text: String,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Answer {
    pub kind: Kind,
    pub number: String,
    pub unit: String,
    pub key: Option<String>,
    pub units: Vec<String>,
    pub numbers: Vec<Span>,
    pub text: String,
    pub label: String,
    pub rounded_at: Option<usize>,
    pub exact: Option<ExactAnswer>,
    pub copies: Vec<AnswerCopy>,
    pub(crate) precision: Option<Arc<crate::render::CopyMenu>>,
    pub may_be_precise: bool,
}

impl Answer {
    pub fn has_copy_ways(&self) -> bool {
        self.copies.len() > 1 || self.may_be_precise && self.rounded_at.is_some()
    }
}

#[derive(Debug, Default, Clone, PartialEq, Eq)]
pub struct Response {
    pub parsed: Option<ParsedLine>,
    pub menus: Vec<Menu>,
    pub error: Option<Error>,
    pub answers: Vec<Answer>,
    pub uses_rates: bool,
    pub many_targets: bool,
    pub units: Vec<String>,
    pub languages: Vec<String>,
    pub readings: Vec<Pick>,
    /// The units that may follow the text, whatever was typed before it.
    pub buttons: Vec<UnitWord>,
}

pub struct Record {
    pub entry: Entry,
    pub scores: Scores,
    pub language_scores: Scores,
}
impl Response {
    pub(crate) fn failure(reason: Reason, span: Span) -> Self {
        Self {
            error: Some(Error { reason, span }),
            ..Self::default()
        }
    }
    /// Project a completed query into history, optionally including a copied row.
    /// The platform commits this only once the query has been accepted.
    pub fn record(&self, text: &str, r: &Request, copied: Option<usize>) -> Option<Record> {
        let first = self.answers.first()?;
        let mut seen = BTreeSet::new();
        let picks = r
            .picks
            .iter()
            .filter(|p| !p.default)
            .chain(&self.readings)
            .filter(|p| seen.insert(p.start))
            .cloned()
            .collect();
        let entry = Entry {
            text: text.trim_end().replace('\t', " "),
            answer: first.label.clone(),
            picks,
        };
        let extra = copied
            .and_then(|i| self.answers.get(i))
            .into_iter()
            .flat_map(|a| &a.units);
        let units = self
            .units
            .iter()
            .chain(extra)
            .map(String::as_str)
            .collect::<Vec<_>>();
        let languages = self
            .languages
            .iter()
            .map(String::as_str)
            .collect::<Vec<_>>();
        let time = r.now.as_millisecond();
        Some(Record {
            entry,
            scores: r.favourites.after(&units, &[], time),
            language_scores: r.languages.after(&languages, &[], time),
        })
    }
}
