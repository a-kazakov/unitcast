#![forbid(unsafe_code)]
use unitcast_history::{Entry, History, Pick, Scores};

#[test]
fn score_storage_decay_and_replacing_a_query() {
    let old = Scores::decode("1.0\t0\tlarge\n0.5\t0\tsmall\nbad\nNaN\t0\tnan\n-1\t4\tnegative");
    assert_eq!(old.encode(), "1.0\t0\tlarge\n0.5\t0\tsmall");
    assert_eq!(old.ranked(-1), [("large", 1.), ("small", 0.5)]);
    let week = 604_800_000;
    assert_eq!(old.ranked(week), [("large", 0.5), ("small", 0.25)]);
    let written = old.after(&["small", "small", "new"], &[], week);
    assert_eq!(
        written.ranked(week),
        [("small", 1.25), ("new", 1.), ("large", 0.5)]
    );
    assert_eq!(
        written
            .after(&["other"], &["small", "new"], week)
            .ranked(week),
        [("other", 1.), ("large", 0.5), ("small", 0.25)]
    );
    assert_eq!(Scores::decode(&written.encode()), written);
    assert!(
        old.ranked(i64::MAX)
            .iter()
            .all(|(_, score)| score.is_finite())
    );
}

#[test]
fn only_the_fifty_most_used_survive() {
    let scores = (0..100).fold(Scores::default(), |s, i| {
        s.after(&[&i.to_string()], &[], i * 86400000)
    });
    assert_eq!(scores.ranked(0).len(), 50);
    let keys: Vec<_> = scores
        .ranked(0)
        .into_iter()
        .map(|(key, _)| key.parse::<usize>().unwrap())
        .collect();
    assert_eq!(keys, (50..100).rev().collect::<Vec<_>>());
}

#[test]
fn picks_round_trip_and_follow_only_untouched_words_in_utf16() {
    for line in [
        "2:4:12*mile^1*hour^-1",
        "7:17:@Birmingham, Alabama:default",
        "2:5:~mil=1000",
    ] {
        assert_eq!(Pick::decode(line).unwrap().encode(), line);
    }
    for invalid in ["garbage", "4:2:name", "a:4:b", "2:3:", "-1:1:key"] {
        assert_eq!(Pick::decode(invalid), None);
    }
    let original = Pick::decode("2:4:1*ounce^1:default").unwrap();
    for (edit, start) in [
        ("8 oz in", 2),
        ("9 oz", 2),
        ("1.8 oz", 4),
        (" oz", 1),
        ("🌏8 oz", 4),
    ] {
        let moved = original.after_edit("8 oz", edit).unwrap();
        assert_eq!(moved.start, start);
        assert!(moved.default);
    }
    assert_eq!(original.after_edit("8 oz", "8 lb"), None);
    assert_eq!(original.after_edit("8 oz", ""), None);
}

#[test]
fn history_identity_ignores_labels_order_and_default_but_preserves_meaning() {
    let entry = Entry::decode("8 oz\t226.8 g\t2:4:1*ounce^1:default").unwrap();
    let replacement = Entry::decode("8 oz\t0.5 lb\t2:4:1*ounce^1").unwrap();
    let other = Entry::decode("8 oz\t236.59 mL\t2:4:1*fluid-ounce^1").unwrap();
    assert!(entry.same_query(&replacement));
    assert!(!entry.same_query(&other));
    let mut history = History::decode(&format!("{}\ninvalid\n{}", entry.encode(), other.encode()));
    history.remember(replacement.clone(), None);
    assert_eq!(
        history.encode(),
        format!("{}\n{}", replacement.encode(), other.encode())
    );
    history.remember(entry.clone(), Some(&other));
    assert_eq!(history.encode(), entry.encode());
    assert_eq!(History::decode(&history.encode()), history);
    for i in 0..1050 {
        history.remember(Entry::decode(&format!("{i}\t{i}")).unwrap(), None);
    }
    assert_eq!(history.encode().lines().count(), 1000);
    assert_eq!(history.encode().lines().last(), Some("50\t50"));
}

#[test]
fn legacy_exponents_survive_storage() {
    let rows = "1.0E7\t0\ta\n0.001\t0\tb\n1.0E-4\t0\tc";
    assert_eq!(Scores::decode(rows).encode(), rows);
}
