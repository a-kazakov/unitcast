#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

// Each worker has its own engine. Join every batch before combining
// the counts, so a failing thread always fails the test.
pub fn run<T: Sync, R: Send>(
    items: &[T],
    limit: usize,
    check: impl Fn(&[T]) -> R + Sync,
) -> Vec<R> {
    let check = &check;
    let workers = std::thread::available_parallelism()
        .map_or(1, usize::from)
        .min(limit);
    std::thread::scope(|scope| {
        let jobs = items
            .chunks(items.len().div_ceil(workers).max(1))
            .map(|batch| scope.spawn(move || check(batch)))
            .collect::<Vec<_>>();
        jobs.into_iter().map(|job| job.join().unwrap()).collect()
    })
}
