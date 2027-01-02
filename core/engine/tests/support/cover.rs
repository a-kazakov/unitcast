#![forbid(unsafe_code)]
//! Smaller sets instead of full products. A fault in a query comes from one of its parts or from a
//! pair of them: a word
//! that is also a unit, a form of a name after a word. So each pair must occur once, rather than in
//! every combination
//! with all the rest.
use std::collections::BTreeMap;

/// A subset of the items that covers every key of all items, in order.
pub fn cover<T, K: Ord>(items: Vec<T>, keys: impl Fn(&T) -> Vec<K>) -> Vec<T> {
    let keys = items.iter().map(keys).collect::<Vec<_>>();
    let mut counts = BTreeMap::<&K, usize>::new();
    // Neighbours share most keys, so the first picks are spread over the list.
    let order = (0..STEP).flat_map(|first| (first..items.len()).step_by(STEP));
    let mut kept = vec![];
    for i in order {
        let own = keys.get(i).into_iter().flatten();
        if own.clone().any(|key| !counts.contains_key(key)) {
            own.for_each(|key| {
                let count = counts.entry(key).or_default();
                *count = count.saturating_add(1);
            });
            kept.push(i);
        }
    }
    // Later ones may cover everything that an earlier one was chosen for.
    kept.retain(|i| {
        let own = || keys.get(*i).into_iter().flatten();
        let is_needed = own().any(|key| counts.get(key) == Some(&1));
        if !is_needed {
            own().for_each(|key| {
                let count = counts.entry(key).or_default();
                *count = count.saturating_sub(1);
            });
        }
        is_needed
    });
    let kept = kept.into_iter().collect::<std::collections::BTreeSet<_>>();
    let items = items.into_iter().enumerate();
    items
        .filter(|(i, _)| kept.contains(i))
        .map(|(_, item)| item)
        .collect()
}

const STEP: usize = 97;
