const HALF_LIFE_MS: f64 = 604_800_000.;
const CAPACITY: usize = 50;

#[derive(Debug, Clone, PartialEq)]
struct Usage {
    key: String,
    score: f64,
    last: i64,
}
impl Usage {
    fn at(&self, now: i64) -> f64 {
        let age = now.saturating_sub(self.last).max(0);
        self.score * 0.5_f64.powf(age as f64 / HALF_LIFE_MS)
    }
}

#[derive(Debug, Default, Clone, PartialEq)]
pub struct Scores(Vec<Usage>);

impl Scores {
    pub fn decode(text: &str) -> Self {
        let mut items: Vec<Usage> = Vec::new();
        for line in text.lines().take(1_000) {
            let mut fields = line.split('\t');
            let score = fields.next().and_then(|s| s.parse::<f64>().ok());
            let last = fields.next().and_then(|s| s.parse().ok());
            if let (Some(score), Some(last), Some(key)) = (score, last, fields.next())
                && score.is_finite()
                && score > 0.
                && !key.is_empty()
            {
                let item = Usage {
                    key: key.to_owned(),
                    score,
                    last,
                };
                if let Some(previous) = items.iter_mut().find(|v| v.key == key) {
                    *previous = item;
                } else {
                    items.push(item);
                }
            }
        }
        Self(items)
    }

    pub fn encode(&self) -> String {
        self.0
            .iter()
            .map(|usage| format!("{}\t{}\t{}", decimal(usage.score), usage.last, usage.key))
            .collect::<Vec<_>>()
            .join("\n")
    }

    pub fn ranked(&self, now: i64) -> Vec<(&str, f64)> {
        let mut scores = self
            .0
            .iter()
            .map(|u| (u.key.as_str(), u.at(now)))
            .collect::<Vec<_>>();
        scores.sort_by(|a, b| b.1.total_cmp(&a.1));
        scores
    }

    /// Only changed rows acquire a new timestamp. A copy and the query
    /// together can contribute at most one use of each key.
    pub fn after(&self, added: &[&str], removed: &[&str], now: i64) -> Self {
        let mut items = self.0.clone();
        let mut seen = std::collections::BTreeSet::new();
        for (&key, change) in removed
            .iter()
            .map(|k| (k, -1.))
            .chain(added.iter().map(|k| (k, 1.)))
        {
            if !seen.insert(key) {
                continue;
            }
            if let Some(item) = items.iter_mut().find(|item| item.key == key) {
                item.score = item.at(now) + change;
                item.last = now;
            } else if change > 0. {
                items.push(Usage {
                    key: key.to_owned(),
                    score: change,
                    last: now,
                });
            }
        }
        items.retain(|item| item.score > 0.);
        items.sort_by(|a, b| b.at(now).total_cmp(&a.at(now)));
        items.truncate(CAPACITY);
        Self(items)
    }
}

// Match the persisted JVM spelling at the two scientific notation thresholds.
fn decimal(score: f64) -> String {
    if (0.001..10_000_000.).contains(&score) {
        return format!("{score:?}");
    }
    let digits = format!("{score:E}");
    match digits.split_once('E') {
        Some((m, e)) if !m.contains('.') => format!("{m}.0E{e}"),
        _ => digits,
    }
}
