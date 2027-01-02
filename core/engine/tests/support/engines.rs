#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]
//! An engine never changes, and building one costs as much as fifty queries. So the tests of a binary share the
//! most common ones, where the only language is also the shown one. In ci they share the others too. That saves a
//! quarter of their time but takes 7 GB of memory, which is too much for a machine with other work.
use std::collections::BTreeMap;
use std::sync::{Arc, LazyLock, Mutex, OnceLock};
use unitcast::Engine;

type Slot = Arc<OnceLock<Arc<Engine>>>;
static ENGINES: Mutex<BTreeMap<String, Slot>> = Mutex::new(BTreeMap::new());
static IS_CI: LazyLock<bool> = LazyLock::new(|| std::env::var_os("CI").is_some());

pub fn engine(active: &[&str], shown: &str) -> Arc<Engine> {
    let build = || Engine::new(active.iter().map(|s| s.to_string()).collect(), shown).unwrap();
    // Hardly any two tests need the same engine with more languages.
    if active != [shown] && (!*IS_CI || active.len() > 2) {
        return Arc::new(build());
    }
    let key = format!("{} {shown}", active.join(","));
    let slot = Slot::clone(ENGINES.lock().unwrap().entry(key).or_default());
    Arc::clone(slot.get_or_init(|| Arc::new(build())))
}
