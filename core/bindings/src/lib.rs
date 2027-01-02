#![forbid(unsafe_code)]
//! UniFFI generates the native ABI. No pointers or platform-specific
//! handles escape into the engine. Positions are UTF-16 offsets.
use jiff::tz::TimeZone;
use std::{
    panic::{AssertUnwindSafe, catch_unwind},
    sync::Arc,
};
use unitcast::{Engine, Pick, Rates, Reason, Request, Scores, ZoneResolver};

mod formula;
pub use formula::*;
mod history;
pub use history::*;
mod output;
pub use output::*;
uniffi::setup_scaffolding!();

/// The platform supplies TZif records if it has newer rules. Unknown
/// names, fixed offsets and malformed records use the bundled resolver.
#[uniffi::export(with_foreign)]
pub trait ZoneData: Send + Sync {
    fn tzif(&self, name: String) -> Option<Vec<u8>>;
}
struct Zones {
    platform: Arc<dyn ZoneData>,
    fallback: Arc<dyn ZoneResolver>,
}
impl ZoneResolver for Zones {
    fn resolve(&self, id: &str) -> Option<TimeZone> {
        self.platform
            .tzif(id.to_owned())
            .filter(|data| data.len() <= 1_048_576)
            .and_then(|data| TimeZone::tzif(id, &data).ok())
            .or_else(|| self.fallback.resolve(id))
    }
}

#[derive(uniffi::Enum)]
pub enum Order {
    MonthFirst,
    DayFirst,
    YearFirst,
}

#[derive(uniffi::Record)]
pub struct Context {
    pub now_ms: i64,
    pub zone: String,
    pub region: String,
    pub decimal: String,
    pub group: String,
    pub order: Order,
    pub hour24: bool,
    pub pairs: bool,
    pub rates: Arc<RateSnapshot>,
    pub picks: Vec<String>,
    pub favourites: String,
    pub languages: String,
    pub local: Vec<String>,
    pub count: i32,
    pub cancellation: Option<Arc<Cancellation>>,
}

impl Context {
    fn request(self, platform: Option<Arc<dyn ZoneData>>) -> Option<Request> {
        let locale = unitcast::LocaleData {
            region: self.region,
            decimal_separator: self.decimal.chars().next()?,
            group_separator: self.group.chars().next(),
            date_order: match self.order {
                Order::MonthFirst => unitcast::DateOrder::MonthFirst,
                Order::DayFirst => unitcast::DateOrder::DayFirst,
                Order::YearFirst => unitcast::DateOrder::YearFirst,
            },
            hour24: self.hour24,
            pairs: self.pairs,
        };
        let mut req = Request::new(
            locale,
            jiff::Timestamp::from_millisecond(self.now_ms).ok()?,
            &self.zone,
            self.rates.0.clone(),
        );
        req.cancelled = self
            .cancellation
            .map(|c| c.0.clone() as Arc<dyn unitcast::Cancellation>);
        if let Some(platform) = platform {
            req.zones = Arc::new(Zones {
                platform,
                fallback: req.zones,
            });
        }
        req.count = usize::try_from(self.count).ok()?.clamp(1, 100);
        req.picks = self
            .picks
            .into_iter()
            .take(1000)
            .filter_map(|p| Pick::decode(&p))
            .collect();
        req.local = self.local.into_iter().collect();
        req.favourites = Scores::decode(&self.favourites);
        req.languages = Scores::decode(&self.languages);
        Some(req)
    }
}

#[derive(uniffi::Object)]
pub struct Reader {
    engine: Engine,
    zones: Option<Arc<dyn ZoneData>>,
}

#[uniffi::export]
pub fn reader(
    active: Vec<String>,
    shown: String,
    zones: Option<Arc<dyn ZoneData>>,
) -> Option<Arc<Reader>> {
    Some(Arc::new(Reader {
        engine: Engine::new(active, &shown).ok()?,
        zones,
    }))
}
#[uniffi::export]
pub fn languages() -> Vec<String> {
    unitcast::language_codes().map(str::to_owned).collect()
}
#[uniffi::export]
pub fn language_for(tag: String) -> Option<String> {
    unitcast::language_code(&tag).map(str::to_owned)
}
#[derive(uniffi::Object)]
pub struct RateSnapshot(Arc<Rates>);

#[derive(uniffi::Object, Default)]
pub struct Cancellation(Arc<std::sync::atomic::AtomicBool>);

#[uniffi::export]
impl Cancellation {
    #[uniffi::constructor]
    pub fn new() -> Arc<Self> {
        Arc::new(Self::default())
    }

    pub fn cancel(&self) {
        self.0.store(true, std::sync::atomic::Ordering::Relaxed);
    }
}

#[derive(uniffi::Record)]
pub struct RateTable {
    pub snapshot: Arc<RateSnapshot>,
    pub date: String,
    pub values: std::collections::HashMap<String, String>,
}

#[uniffi::export]
pub fn read_rates(feed: String) -> Option<RateTable> {
    let rates = Rates::parse(&feed).ok()?;
    Some(RateTable {
        date: rates.date.to_string(),
        values: rates.decimals().map(|(k, v)| (k.to_owned(), v)).collect(),
        snapshot: Arc::new(RateSnapshot(Arc::new(rates))),
    })
}

#[uniffi::export]
impl Reader {
    pub fn answer(&self, text: String, context: Context) -> Output {
        catch_unwind(AssertUnwindSafe(|| {
            let Some(r) = context.request(self.zones.clone()) else {
                return Output::failure(&text, Reason::InvalidContext);
            };
            let result = self.engine.answer(&text, &r);
            Output::from_response(&text, &r, result)
        }))
        .unwrap_or_else(|_| Output::failure(&text, Reason::Internal))
    }

    /// Queries with international unit symbols, in the symbols that the
    /// buttons have. One without such symbols stays as it is.
    pub fn in_own_symbols(&self, queries: Vec<String>, context: Context) -> Vec<String> {
        let Some(r) = context.request(self.zones.clone()) else {
            return queries;
        };
        queries
            .iter()
            .map(|text| self.engine.in_own_symbols(text, &r))
            .collect()
    }
}

#[uniffi::export]
pub fn zone_data_version() -> Option<String> {
    unitcast::BundledZones::version().map(str::to_owned)
}

/// A sequence preserves the order of equal scores across the language boundary.
#[derive(uniffi::Record)]
pub struct ScoredKey {
    pub key: String,
    pub score: f64,
}

#[uniffi::export]
pub fn ranked_scores(stored: String, now_ms: i64) -> Vec<ScoredKey> {
    catch_unwind(|| {
        Scores::decode(&stored)
            .ranked(now_ms)
            .into_iter()
            .map(|(key, score)| ScoredKey {
                key: key.to_owned(),
                score,
            })
            .collect()
    })
    .unwrap_or_default()
}

/// Apply a single edit to the latest stored scores inside the platform transaction.
#[uniffi::export]
pub fn update_scores(
    stored: String,
    added: Vec<String>,
    removed: Vec<String>,
    now_ms: i64,
) -> String {
    catch_unwind(|| {
        let added: Vec<_> = added.iter().map(String::as_str).collect();
        let removed: Vec<_> = removed.iter().map(String::as_str).collect();
        Scores::decode(&stored)
            .after(&added, &removed, now_ms)
            .encode()
    })
    .unwrap_or(stored)
}
