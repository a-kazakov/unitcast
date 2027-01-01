#![forbid(unsafe_code)]
//! The persisted rows are also the input to another device's next query.
//! Times are Unix milliseconds. Equal scores keep their previous order.

mod scores;
pub use scores::Scores;

#[derive(Debug, Clone, PartialEq, Eq, PartialOrd, Ord)]
pub struct Pick {
    pub start: usize,
    pub end: usize,
    pub reading: String,
    pub default: bool,
}

impl Pick {
    pub fn decode(line: &str) -> Option<Self> {
        let body = line.strip_suffix(":default");
        let mut parts = body.unwrap_or(line).splitn(3, ':');
        let start = parts.next()?.parse().ok()?;
        let end = parts.next()?.parse().ok()?;
        let reading = parts.next()?;
        (start <= end && end <= 20_000 && !reading.is_empty() && !reading.contains(['\t', '\n']))
            .then(|| Self {
                start,
                end,
                reading: reading.to_owned(),
                default: body.is_some(),
            })
    }

    pub fn encode(&self) -> String {
        let tail = if self.default { ":default" } else { "" };
        format!("{}:{}:{}{tail}", self.start, self.end, self.reading)
    }

    /// Keep picks wholly inside the common prefix or the non-overlapping suffix.
    /// Offsets in both strings count UTF-16 code units, including surrogate pairs.
    pub fn after_edit(&self, before: &str, after: &str) -> Option<Self> {
        let prefix = before
            .chars()
            .zip(after.chars())
            .take_while(|(a, b)| a == b)
            .map(|(c, _)| c.len_utf16())
            .sum::<usize>();
        if self.end <= prefix {
            return Some(self.clone());
        }
        let old = before.encode_utf16().count();
        let new = after.encode_utf16().count();
        let suffix = before
            .chars()
            .rev()
            .zip(after.chars().rev())
            .take_while(|(a, b)| a == b)
            .map(|(c, _)| c.len_utf16())
            .sum::<usize>()
            .min(old.min(new).checked_sub(prefix)?);
        if self.start < old.checked_sub(suffix)? {
            return None;
        }
        Some(Self {
            start: new.checked_sub(old.checked_sub(self.start)?)?,
            end: new.checked_sub(old.checked_sub(self.end)?)?,
            ..self.clone()
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Entry {
    pub text: String,
    pub answer: String,
    pub picks: Vec<Pick>,
}

impl Entry {
    pub fn decode(line: &str) -> Option<Self> {
        let mut fields = line.split('\t');
        Some(Self {
            text: fields.next()?.to_owned(),
            answer: fields.next()?.to_owned(),
            picks: fields.filter_map(Pick::decode).collect(),
        })
    }

    pub fn encode(&self) -> String {
        [&self.text, &self.answer]
            .into_iter()
            .map(|s| s.replace(['\t', '\n'], " "))
            .chain(self.picks.iter().map(Pick::encode))
            .collect::<Vec<_>>()
            .join("\t")
    }

    pub fn same_query(&self, other: &Self) -> bool {
        fn readings(entry: &Entry) -> std::collections::BTreeSet<(usize, usize, &str)> {
            entry
                .picks
                .iter()
                .map(|p| (p.start, p.end, p.reading.as_str()))
                .collect()
        }
        self.text == other.text && readings(self) == readings(other)
    }
}

const CAPACITY: usize = 1_000;
#[derive(Default, Debug, Clone, PartialEq, Eq)]
pub struct History(Vec<Entry>);

impl History {
    pub fn into_entries(self) -> Vec<Entry> {
        self.0
    }

    /// Restore cleared entries behind any newer ones.
    pub fn restore(&mut self, entries: impl IntoIterator<Item = Entry>) {
        self.0.extend(
            entries
                .into_iter()
                .take(CAPACITY.saturating_sub(self.0.len())),
        );
    }

    pub fn decode(text: &str) -> Self {
        Self(
            text.lines()
                .filter_map(Entry::decode)
                .take(CAPACITY)
                .collect(),
        )
    }
    pub fn encode(&self) -> String {
        self.0
            .iter()
            .map(Entry::encode)
            .collect::<Vec<_>>()
            .join("\n")
    }
    pub fn remember(&mut self, entry: Entry, replaced: Option<&Entry>) {
        self.0
            .retain(|old| !old.same_query(&entry) && !replaced.is_some_and(|e| old.same_query(e)));
        self.0.insert(0, entry);
        self.0.truncate(CAPACITY);
    }
}
