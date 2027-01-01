//! Storage uses the same UTF-16 pick offsets as the answer menus.
use unitcast::{Entry, History, Pick};

#[derive(Clone, uniffi::Record)]
pub struct SavedEntry {
    pub text: String,
    pub answer: String,
    pub picks: Vec<String>,
}

impl From<SavedEntry> for Entry {
    fn from(row: SavedEntry) -> Self {
        Self {
            text: row.text,
            answer: row.answer,
            picks: row.picks.iter().filter_map(|s| Pick::decode(s)).collect(),
        }
    }
}

#[uniffi::export]
pub fn read_history(stored: String) -> Vec<SavedEntry> {
    History::decode(&stored)
        .into_entries()
        .into_iter()
        .map(|e| SavedEntry {
            text: e.text,
            answer: e.answer,
            picks: e.picks.iter().map(Pick::encode).collect(),
        })
        .collect()
}

#[uniffi::export]
pub fn remember(stored: String, entry: SavedEntry, replaced: Option<SavedEntry>) -> String {
    let mut history = History::decode(&stored);
    history.remember(entry.into(), replaced.map(Entry::from).as_ref());
    history.encode()
}

#[uniffi::export]
pub fn restore_history(stored: String, entries: Vec<SavedEntry>) -> String {
    let mut history = History::decode(&stored);
    history.restore(entries.into_iter().map(Entry::from));
    history.encode()
}

#[uniffi::export]
pub fn same_query(a: SavedEntry, b: SavedEntry) -> bool {
    Entry::from(a).same_query(&b.into())
}

#[uniffi::export]
pub fn moved_picks(picks: Vec<String>, before: String, after: String) -> Vec<String> {
    picks
        .into_iter()
        .filter_map(|s| {
            Pick::decode(&s)?
                .after_edit(&before, &after)
                .map(|p| p.encode())
        })
        .collect()
}
