use unitcast::{Pick, Reason, Request, Response};

pub type CopyWay = unitcast::Way;

#[uniffi::remote(Enum)]
pub enum CopyWay {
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

pub type AnswerKind = unitcast::Kind;

#[uniffi::remote(Enum)]
pub enum AnswerKind {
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

fn position(x: usize) -> i32 {
    i32::try_from(x).unwrap_or(i32::MAX)
}

#[derive(uniffi::Record)]
pub struct Span {
    pub start: i32,
    pub end: i32,
}
impl From<unitcast::Span> for Span {
    fn from(s: unitcast::Span) -> Self {
        Self {
            start: position(s.start),
            end: position(s.end),
        }
    }
}
#[derive(uniffi::Record)]
pub struct Failure {
    pub reason: String,
    pub span: Span,
}
#[derive(uniffi::Record)]
pub struct Segment {
    pub source: Span,
    pub printed: Span,
}
#[derive(uniffi::Record)]
pub struct Parsed {
    pub text: String,
    pub segments: Vec<Segment>,
}
#[derive(uniffi::Record)]
pub struct Choice {
    pub reading: String,
    pub name: String,
}
#[derive(uniffi::Record)]
pub struct Menu {
    pub span: Span,
    pub selected: String,
    pub options: Vec<Choice>,
}
#[derive(uniffi::Record)]
pub struct Button {
    pub key: String,
    pub text: String,
}
#[derive(uniffi::Record)]
pub struct Recorded {
    pub entry: String,
    pub scores: String,
    pub languages: String,
}
#[derive(uniffi::Record)]
pub struct CopyText {
    pub way: CopyWay,
    pub text: String,
    pub shown: String,
    pub digits: i32,
}

impl From<unitcast::AnswerCopy> for CopyText {
    fn from(copy: unitcast::AnswerCopy) -> Self {
        Self {
            way: copy.way,
            text: copy.text,
            shown: copy.shown,
            digits: position(copy.digits),
        }
    }
}
#[derive(uniffi::Record)]
pub struct Exact {
    pub number: String,
    pub unit: String,
    pub text: String,
}
#[derive(uniffi::Object)]
pub struct Precision(unitcast::Answer);

#[uniffi::export]
impl Precision {
    pub fn copies(&self) -> Vec<CopyText> {
        std::panic::catch_unwind(std::panic::AssertUnwindSafe(|| {
            self.0.precise().into_iter().map(Into::into).collect()
        }))
        .unwrap_or_default()
    }
}

#[derive(uniffi::Record)]
pub struct Row {
    pub kind: AnswerKind,
    pub number: String,
    pub unit: String,
    pub key: Option<String>,
    pub units: Vec<String>,
    pub numbers: Vec<Span>,
    pub text: String,
    pub label: String,
    pub rounded_at: Option<i32>,
    pub exact: Option<Exact>,
    pub copies: Vec<CopyText>,
    pub precision: Option<std::sync::Arc<Precision>>,
    pub may_be_precise: bool,
}
impl From<unitcast::Answer> for Row {
    fn from(a: unitcast::Answer) -> Self {
        Self {
            precision: a
                .may_be_precise
                .then(|| std::sync::Arc::new(Precision(a.clone()))),
            kind: a.kind,
            number: a.number,
            unit: a.unit,
            key: a.key,
            units: a.units,
            numbers: a.numbers.into_iter().map(Into::into).collect(),
            text: a.text,
            label: a.label,
            rounded_at: a.rounded_at.map(position),
            exact: a.exact.map(|e| Exact {
                number: e.number,
                unit: e.unit,
                text: e.text,
            }),
            copies: a.copies.into_iter().map(Into::into).collect(),
            may_be_precise: a.may_be_precise,
        }
    }
}
#[derive(uniffi::Record, Default)]
pub struct Output {
    pub parsed: Option<Parsed>,
    pub menus: Vec<Menu>,
    pub error: Option<Failure>,
    pub answers: Vec<Row>,
    pub uses_rates: bool,
    pub many_targets: bool,
    pub units: Vec<String>,
    pub languages: Vec<String>,
    pub readings: Vec<String>,
    pub buttons: Option<Vec<Button>>,
    pub record: Option<Recorded>,
}
impl Output {
    pub(super) fn failure(text: &str, reason: Reason) -> Self {
        Self {
            error: Some(Failure {
                reason: reason.code().to_owned(),
                span: Span {
                    start: 0,
                    end: position(text.encode_utf16().count()),
                },
            }),
            ..Self::default()
        }
    }
    pub(super) fn from_response(text: &str, request: &Request, result: Response) -> Self {
        let record = result.record(text, request, None).map(|r| Recorded {
            entry: r.entry.encode(),
            scores: r.scores.encode(),
            languages: r.language_scores.encode(),
        });
        Self {
            record,
            parsed: result.parsed.map(|p| Parsed {
                text: p.text,
                segments: p
                    .segments
                    .into_iter()
                    .map(|s| Segment {
                        printed: s.printed.into(),
                        source: s.source.into(),
                    })
                    .collect(),
            }),
            menus: result
                .menus
                .into_iter()
                .map(|m| Menu {
                    span: m.span.into(),
                    selected: m.selected,
                    options: m
                        .options
                        .into_iter()
                        .map(|c| Choice {
                            reading: c.reading,
                            name: c.name,
                        })
                        .collect(),
                })
                .collect(),
            error: result.error.map(|e| Failure {
                reason: e.reason.code().to_owned(),
                span: e.span.into(),
            }),
            answers: result.answers.into_iter().map(Into::into).collect(),
            units: result.units,
            languages: result.languages,
            uses_rates: result.uses_rates,
            many_targets: result.many_targets,
            readings: result.readings.iter().map(Pick::encode).collect(),
            buttons: result.buttons.map(|list| {
                list.into_iter()
                    .map(|b| Button {
                        key: b.key,
                        text: b.text,
                    })
                    .collect()
            }),
        }
    }
}
