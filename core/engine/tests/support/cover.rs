#![forbid(unsafe_code)]
//! Smaller sets instead of full products. A fault in a query comes from one of its parts or from two that meet: a word
//! that is also a unit, a form of a name after a word. So each pair has to occur once, and not in every combination
//! with all the rest.
use std::collections::BTreeMap;

/// Enough of the items to have every key that any of them has, in their order.
pub fn cover<T, K: Ord>(items: Vec<T>, keys: impl Fn(&T) -> Vec<K>) -> Vec<T> {
    let keys = items.iter().map(keys).collect::<Vec<_>>();
    let mut counts = BTreeMap::<&K, usize>::new();
    // Neighbours have most keys in common, so the first ones are taken from all over the list.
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
    // Later ones can have everything that an earlier one was taken for.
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
