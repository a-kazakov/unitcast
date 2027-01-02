use crate::{Engine, Request};
use unitcast_catalog::{Catalog, Factor, key, single_id};
use unitcast_converter::Preferences;
use unitcast_history::Pick;
use unitcast_number::{decimal, finite_decimal, integer};
use unitcast_parser::{Query, Reading, ReadingChoice, Span, UnitReading};

pub(crate) fn signed(reading: &Reading) -> Option<String> {
    match reading {
        Reading::Zone(id) => Some(format!("@{id}")),
        Reading::Word(id) => Some(format!("~{id}")),
        Reading::Unit(_) => None,
    }
}

pub(crate) fn code(reading: &Reading) -> String {
    if let Reading::Unit(u) = reading {
        let mut s = finite_decimal(&u.count).unwrap_or_default();
        for (id, power) in &u.factors {
            s.push_str(&format!("*{id}^{power}"));
        }
        s
    } else {
        signed(reading).unwrap_or_default()
    }
}

fn non_unit(key: &str) -> Option<Reading> {
    key.strip_prefix('@')
        .map(|s| Reading::Zone(s.into()))
        .or_else(|| key.strip_prefix('~').map(|s| Reading::Word(s.into())))
}

fn choice(c: &Catalog, p: &Pick) -> Option<ReadingChoice> {
    let span = Span {
        start: p.start,
        end: p.end,
    };
    if let Some(reading) = non_unit(&p.reading) {
        return Some(ReadingChoice { span, reading });
    }
    let (count, keys) = p.reading.split_once('*')?;
    let count = decimal(count).ok()?;
    let factors = c.expression(keys)?;
    if factors.is_empty() {
        return None;
    }
    Some(ReadingChoice {
        span,
        reading: Reading::Unit(UnitReading { factors, count }),
    })
}

pub(crate) fn usual(c: &Catalog, unit: &[Factor]) -> String {
    key(&unit
        .iter()
        .map(|(id, n)| {
            let bare = single_id(id).unwrap_or(id);
            let name = c.unit(bare).map_or(bare, |u| u.usual_id());
            let prefix = id.strip_suffix(bare).unwrap_or_default();
            (format!("{prefix}{name}"), *n)
        })
        .collect::<Vec<_>>())
}

impl Engine {
    /// A query without the preferences of the user, for checking a text that is shown.
    pub(crate) fn plain_query(r: &Request) -> Query {
        Query {
            cancelled: r.cancelled.clone(),
            text: String::new(),
            now: r.now,
            zone: r.zone.clone(),
            locale: r.locale.clone(),
            zones: r.zones.clone(),
            preferred: Default::default(),
            local: Default::default(),
            choices: vec![],
            seen: vec![],
            languages: Default::default(),
        }
    }

    pub(crate) fn settings(&self, text: &str, r: &Request) -> (Query, Preferences) {
        let now = r
            .now
            .as_millisecond()
            .div_euclid(3_600_000)
            .saturating_mul(3_600_000);
        let (mut seen, mut choices) = (Vec::new(), Vec::new());
        for pick in &r.picks {
            if let Some(read) = choice(&self.catalog, pick)
                && read.span.text(text).is_some()
            {
                if pick.default {
                    seen.push(read);
                } else {
                    choices.push(read);
                }
            }
        }
        let mut prefs = Preferences::default();
        let mut preferred = std::collections::BTreeMap::new();
        for (k, score) in r.favourites.ranked(now) {
            if let Some(reading) = non_unit(k) {
                preferred.insert(reading, score);
                continue;
            }
            if let Some(factors) = self.catalog.expression(k).filter(|u| !u.is_empty()) {
                let mut readings = std::collections::BTreeSet::new();
                for (id, _) in &factors {
                    if let Some(name) = single_id(id) {
                        for u in self.catalog.followers(name) {
                            readings.insert(Reading::Unit(UnitReading::single(&u.id)));
                        }
                    }
                }
                readings.insert(Reading::Unit(UnitReading {
                    factors,
                    count: integer(1),
                }));
                for reading in readings {
                    *preferred.entry(reading).or_default() += score;
                }
            } else if !self.catalog.sets.iter().any(|s| s.key == k) {
                continue;
            }
            prefs.uses.push((k.to_owned(), score));
        }
        let mut local = std::collections::BTreeSet::new();
        for name in &r.local {
            if let Some(factors) = self.catalog.expression(name).filter(|u| !u.is_empty()) {
                prefs.local.insert(name.clone());
                local.insert(Reading::Unit(UnitReading {
                    factors,
                    count: integer(1),
                }));
            }
        }
        if !local.is_empty() {
            for u in &self.catalog.units {
                if u.scale
                    .currency
                    .as_ref()
                    .is_some_and(|s| prefs.local.contains(s))
                {
                    local.insert(Reading::Unit(UnitReading::single(&u.id)));
                }
            }
        }
        let query = Query {
            text: text.into(),
            preferred,
            local,
            choices,
            seen,
            languages: r
                .languages
                .ranked(now)
                .into_iter()
                .map(|(k, v)| (k.to_owned(), v))
                .collect(),
            ..Self::plain_query(r)
        };
        (query, prefs)
    }
}
