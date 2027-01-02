#![forbid(unsafe_code)]

/// One in `n` combinations of three lists, by the places in them, instead of all. Every pair of two entries is in one of
/// them, if the third list has at least `n` entries.
pub fn meets(n: usize, places: [usize; 3]) -> bool {
    places.iter().sum::<usize>().is_multiple_of(n)
}
