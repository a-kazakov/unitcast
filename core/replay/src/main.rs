#![forbid(unsafe_code)]
//! Replay one request per line on a host, including the projection into storage.
//! Keep machine-readable answers on stdout and timing on stderr.
use serde::{Deserialize, Serialize};
use serde_json::{Value, json};
use std::error::Error;
use std::io::{self, BufRead, BufWriter, Write};
use std::sync::Arc;
use std::time::{Duration, Instant};
use unitcast::{
    Answer, AnswerCopy, Engine, Pick, Rates, Request, Response, Scores, Span, locale_of,
};

type Result<T> = std::result::Result<T, Box<dyn Error>>;

#[derive(Deserialize)]
#[serde(default, deny_unknown_fields)]
struct Input {
    text: String,
    active: Vec<String>,
    shown: String,
    format: String,
    region: Option<String>,
    now: String,
    zone: String,
    hourly: Option<bool>,
    count: usize,
    picks: Vec<String>,
    favourites: String,
    languages: String,
    copy: Option<usize>,
}

impl Default for Input {
    fn default() -> Self {
        Self {
            text: String::new(),
            active: vec!["en".into()],
            shown: "en".into(),
            format: "en".into(),
            region: None,
            now: "2026-12-30T05:36:00Z".into(),
            zone: "America/Los_Angeles".into(),
            hourly: None,
            count: 24,
            picks: vec![],
            favourites: String::new(),
            languages: String::new(),
            copy: None,
        }
    }
}

impl Input {
    fn request(&self, rates: Arc<Rates>) -> Result<Request> {
        let mut locale =
            locale_of(&self.format).map_err(|_| format!("unknown format {:?}", self.format))?;
        if let Some(region) = &self.region {
            locale.region.clone_from(region);
        }
        if let Some(hour24) = self.hourly {
            locale.hour24 = hour24;
        }
        let mut r = Request::new(locale, self.now.parse()?, &self.zone, rates);
        r.count = self.count;
        r.picks = self.picks.iter().filter_map(|p| Pick::decode(p)).collect();
        r.favourites = Scores::decode(&self.favourites);
        r.languages = Scores::decode(&self.languages);
        // A missing home region means that the device provided no preference,
        // even if the display locale itself includes a region.
        if let Some(region) = &self.region
            && let Some((_, key)) = include_str!("../regions.txt")
                .lines()
                .filter_map(|l| l.split_once(' '))
                .find(|(country, _)| country.eq_ignore_ascii_case(region))
            && r.rates.values.contains_key(key)
        {
            r.local.insert(key.into());
        }
        Ok(r)
    }
}

fn span(s: Span) -> Value {
    json!({"start":s.start,"end":s.end})
}

fn copies(list: &[AnswerCopy]) -> Vec<Value> {
    list.iter()
        .map(|c| {
            json!({
                "way":format!("{:?}",c.way),"text":c.text,"shown":c.shown,"digits":c.digits
            })
        })
        .collect()
}

fn answer(a: &Answer) -> Value {
    let exact = a
        .exact
        .as_ref()
        .map(|e| json!({"number":e.number,"unit":e.unit,"text":e.text}));
    json!({
        "kind":format!("{:?}",a.kind),"number":a.number,"unit":a.unit,"key":a.key,
        "units":a.units,"numbers":a.numbers.iter().copied().map(span).collect::<Vec<_>>(),
        "text":a.text,"label":a.label,"rounded_at":a.rounded_at,"exact":exact,
        "copies":copies(&a.copies),"precise":copies(&a.precise()),
        "may_be_precise":a.may_be_precise,"has_copy_ways":a.has_copy_ways()
    })
}

fn output(q: &Input, r: &Request, result: &Response) -> Value {
    let mut fields = serde_json::Map::new();
    let buttons = result.buttons.as_ref().map(|words| {
        words
            .iter()
            .map(|w| json!({"key":w.key,"text":w.text}))
            .collect::<Vec<_>>()
    });
    fields.insert("buttons".into(), json!(buttons));
    if let Some(error) = &result.error {
        fields.insert(
            "error".into(),
            json!(Problem {
                reason: format!("{:?}", error.reason),
                span: span(error.span)
            }),
        );
    }
    if let Some(parsed) = &result.parsed {
        let segments = parsed
            .segments
            .iter()
            .map(|s| json!({"printed":span(s.printed),"source":span(s.source)}))
            .collect::<Vec<_>>();
        fields.insert(
            "parsed".into(),
            json!({"text":parsed.text,"segments":segments}),
        );
        let menus = result
            .menus
            .iter()
            .map(|m| {
                let options = m
                    .options
                    .iter()
                    .map(|choice| json!({"reading":choice.reading,"name":choice.name}))
                    .collect::<Vec<_>>();
                json!(Menu {
                    span: span(m.span),
                    selected: &m.selected,
                    options
                })
            })
            .collect::<Vec<_>>();
        fields.insert("menus".into(), Value::Array(menus));
    }
    if let Some(record) = result.record(&q.text, r, q.copy) {
        fields.insert("uses_rates".into(), json!(result.uses_rates));
        fields.insert("rates_date".into(), json!(r.rates.date.to_string()));
        fields.insert("many_targets".into(), json!(result.many_targets));
        fields.insert("units".into(), json!(result.units));
        fields.insert("languages".into(), json!(result.languages));
        fields.insert(
            "answers".into(),
            Value::Array(result.answers.iter().map(answer).collect()),
        );
        fields.insert(
            "readings".into(),
            json!(result.readings.iter().map(Pick::encode).collect::<Vec<_>>()),
        );
        fields.insert("history".into(), json!(record.entry.encode()));
        fields.insert("scores".into(), json!(record.scores.encode()));
        fields.insert(
            "language_scores".into(),
            json!(record.language_scores.encode()),
        );
    }
    Value::Object(fields)
}

fn main() -> Result<()> {
    let feed = std::fs::read_to_string(std::env::var("RATES")?)?;
    let rates = Arc::new(Rates::parse(&feed).map_err(|e| format!("invalid rates: {e:?}"))?);
    let mut reader: Option<(Vec<String>, String, Engine)> = None;
    let mut elapsed = Duration::ZERO;
    let mut rows = 0u64;
    let mut out = BufWriter::new(io::stdout().lock());
    let mut log = io::stderr().lock();
    for line in io::stdin().lock().lines() {
        let q: Input = serde_json::from_str(&line?)?;
        let r = q.request(Arc::clone(&rates))?;
        let start = Instant::now();
        if reader
            .as_ref()
            .is_none_or(|(active, shown, _)| q.active != *active || q.shown != *shown)
        {
            let engine = Engine::new(q.active.clone(), &q.shown)
                .map_err(|e| format!("engine failed: {e:?}"))?;
            reader = Some((q.active.clone(), q.shown.clone(), engine));
        }
        let (_, _, engine) = reader.as_ref().ok_or("missing engine")?;
        let result = engine.answer(&q.text, &r);
        let duration = start.elapsed();
        if rows == 0 {
            writeln!(
                log,
                "First including reader, answer and buttons: {} us",
                duration.as_micros()
            )?;
        }
        rows = rows.saturating_add(1);
        elapsed = elapsed.saturating_add(duration);
        serde_json::to_writer(&mut out, &output(&q, &r, &result))?;
        writeln!(out)?;
    }
    out.flush()?;
    writeln!(log, "rows={rows} total_ns={}", elapsed.as_nanos())?;
    Ok(())
}

#[derive(Serialize)]
struct Problem {
    reason: String,
    span: Value,
}

#[derive(Serialize)]
struct Menu<'a> {
    span: Value,
    selected: &'a str,
    options: Vec<Value>,
}
