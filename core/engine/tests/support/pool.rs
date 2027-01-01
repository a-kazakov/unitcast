#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used)]

use std::sync::{Arc, Mutex, mpsc};
use std::thread;

// Languages vary widely in cost. Feed ready work to the next idle worker,
// bounding the number of live catalogs. Keep reports in the input order.
pub fn map<T: Send, R: Send>(
    items: impl IntoIterator<Item = T>,
    limit: usize,
    check: impl Fn(T) -> R + Sync,
) -> Vec<R> {
    let workers = thread::available_parallelism()
        .map_or(1, usize::from)
        .min(limit);
    if workers <= 1 {
        return items.into_iter().map(check).collect();
    }
    let (send, receive) = mpsc::sync_channel::<(usize, T)>(workers);
    let pending = Arc::new(Mutex::new(receive));
    let check = &check;
    thread::scope(|scope| {
        let jobs = (0..workers)
            .map(|_| {
                let queue = Arc::clone(&pending);
                scope.spawn(move || {
                    std::iter::from_fn(|| queue.lock().unwrap().recv().ok())
                        .map(|(i, item)| (i, check(item)))
                        .collect::<Vec<_>>()
                })
            })
            .collect::<Vec<_>>();
        drop(pending);
        for item in items.into_iter().enumerate() {
            send.send(item).unwrap();
        }
        drop(send);
        let mut output = jobs
            .into_iter()
            .flat_map(|job| job.join().unwrap())
            .collect::<Vec<_>>();
        output.sort_unstable_by_key(|r| r.0);
        output.into_iter().map(|(_, result)| result).collect()
    })
}
