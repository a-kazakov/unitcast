#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]
use unitcast_bindings::*;

fn fixture() -> Context {
    Context {
        now_ms: 1_798_608_960_000,
        zone: "America/Los_Angeles".into(),
        region: "US".into(),
        decimal: ".".into(),
        group: ",".into(),
        order: Order::MonthFirst,
        hour24: false,
        pairs: false,
        rates: read_rates(include_str!("../../data/corpus/rates-usd.json").into())
            .unwrap()
            .snapshot,
        cancellation: None,
        picks: vec![],
        favourites: String::new(),
        languages: String::new(),
        local: vec![],
        count: 24,
    }
}

#[test]
fn unicode_offsets_menus_copies_and_history() {
    let reader = reader(vec!["en".into()], "en".into(), None).unwrap();
    let first = reader.answer("8 oz".into(), fixture());
    let menu = &first.menus[0];
    assert!(menu.options.len() >= 2);
    let mut chosen = fixture();
    chosen.picks = vec![format!(
        "{}:{}:{}",
        menu.span.start, menu.span.end, menu.options[1].reading
    )];
    let other = reader.answer("8 oz".into(), chosen);
    assert_ne!(first.parsed.unwrap().text, other.parsed.unwrap().text);
    assert!(!other.answers[0].copies.is_empty());
    assert!(other.readings[0].contains(&menu.options[1].reading));
    assert!(
        other
            .record
            .unwrap()
            .entry
            .contains(&menu.options[1].reading)
    );
    let failed = reader.answer("10 🪐".into(), fixture()).error.unwrap();
    assert_eq!((failed.span.start, failed.span.end), (3, 5));
}
#[test]
fn invalid_context_is_a_normal_error() {
    let e = reader(vec!["en".into()], "en".into(), None).unwrap();
    let mut bad = fixture();
    assert!(read_rates(String::new()).is_none());
    bad.decimal.clear();
    assert_eq!(
        e.answer("1".into(), bad).error.unwrap().reason,
        "invalid_context"
    );
    assert_eq!(e.answer("3 + 4".into(), fixture()).answers[0].text, "7");
}

#[test]
fn update_installed_scores_in_place() {
    let stored = "2.0\t0\tfirst\ninvalid\n1.0\t0\tsecond".to_owned();
    let now = 604_800_000;
    let ranked = ranked_scores(stored.clone(), now);
    assert_eq!(ranked[0].key, "first");
    assert_eq!(ranked[0].score, 1.0);
    let next = update_scores(stored, vec!["second".into()], vec!["first".into()], now);
    assert_eq!(next, "1.5\t604800000\tsecond");
}

#[test]
fn a_cancelled_request_does_not_affect_the_shared_reader_or_rates() {
    let engine = reader(vec!["en".into()], "en".into(), None).unwrap();
    let stop = Cancellation::new();
    let mut first = fixture();
    first.cancellation = Some(stop.clone());
    let mut again = fixture();
    again.rates = first.rates.clone();
    stop.cancel();
    assert!(engine.answer("3 + 4".into(), first).answers.is_empty());
    let result = engine.answer("1 / 3".into(), again);
    assert_eq!(result.answers[0].number, "0.3333333333");
    let precision = result.answers[0].precision.as_ref().unwrap();
    assert!(precision.copies().iter().any(|c| c.digits == 100));
}

#[test]
fn installed_history_retains_picks_across_edits_and_restore() {
    let old = "8 oz\t0.24 L\t2:4:1*fluid-ounce^1:default";
    let mut entries = read_history(old.into());
    let prior = entries.pop().unwrap();
    let explicit = SavedEntry {
        text: "8 oz".into(),
        answer: "236.59 mL".into(),
        picks: vec!["2:4:1*fluid-ounce^1".into()],
    };
    assert!(same_query(prior, explicit.clone()));
    let next = remember(old.into(), explicit.clone(), None);
    assert_eq!(next, "8 oz\t236.59 mL\t2:4:1*fluid-ounce^1");
    let restored = restore_history("3 + 4\t7".into(), vec![explicit.clone()]);
    assert_eq!(restored, format!("3 + 4\t7\n{next}"));
    let moved = moved_picks(explicit.picks, "8 oz".into(), "1.8 oz".into());
    assert_eq!(moved, ["4:6:1*fluid-ounce^1"]);
}
