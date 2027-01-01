//! Every selectable reading has to give the same expression as an
//! independent parse with the same choices, including simultaneous edits.
use super::{World, repeated, rows};
use unitcast_parser::ReadingChoice;

fn all(w: &World, text: &str) -> usize {
    let q = w.query(text);
    let Ok(prepared) = w.p.analyze(&q) else {
        return 0;
    };
    let Ok(current) = prepared.read() else {
        return 0;
    };
    let mut attempts: Vec<_> = current
        .ambiguous_words
        .iter()
        .flat_map(|word| {
            word.options
                .iter()
                .filter(|r| **r != word.selected)
                .map(|r| {
                    vec![ReadingChoice {
                        span: word.span,
                        reading: r.clone(),
                    }]
                })
        })
        .collect();
    if let [first, .., last] = current.ambiguous_words.as_slice() {
        let both = [first, last]
            .into_iter()
            .map(|w| ReadingChoice {
                span: w.span,
                reading: w
                    .options
                    .iter()
                    .rev()
                    .find(|r| **r != w.selected)
                    .unwrap()
                    .clone(),
            })
            .collect();
        attempts.push(both);
    }
    let count = attempts.len();
    for choices in attempts {
        let mut changed = q.clone();
        changed.choices = choices;
        let old = prepared.with_choices(changed.choices.clone());
        let fresh = w.p.parse(&changed);
        match (old, fresh) {
            (Ok(a), Ok(b)) => assert!(a.tree.same_meaning(&b.tree), "{text} {:?}", changed.choices),
            (a, b) => assert_eq!(a.err(), b.err(), "{text} {:?}", changed.choices),
        }
    }
    count
}

#[test]
fn choices_in_long_queries() {
    let w = World::new(&["en", "es", "de"]);
    for part in [
        "8 oz",
        "1 min",
        "5 in",
        "3 m per min",
        "10% of 5 oz",
        "9:00 - 1 min",
        "max(1 min, 2 oz)",
    ] {
        for sign in [" + ", " - ", " * ", " / ", " "] {
            let text = repeated(part, 12, sign);
            let count = all(&w, &text);
            if part == "8 oz" && sign == " + " {
                assert!(count > 12);
            }
            all(&w, &format!("{text} in oz"));
        }
    }
}
#[test]
fn choices_in_corpus_and_language_rows() {
    let corpus = rows()
        .map(|row| row["query"].as_str().unwrap().to_owned())
        .collect::<Vec<_>>();
    let sets = [
        &["en"][..],
        &["de", "en"],
        &["es", "ar"],
        &["ko", "ja", "en"],
    ];
    super::batches::run(&sets, 4, |batch| {
        for codes in batch {
            let w = World::new(codes);
            for query in &corpus {
                all(&w, query);
            }
        }
    });
    let languages = unitcast_catalog::language_codes()
        .filter(|s| *s != "en")
        .collect::<Vec<_>>();
    super::batches::run(&languages, 6, |batch| {
        for &code in batch {
            let w = World::new(&[code, "en"]);
            let text =
                std::fs::read_to_string(format!("../data/corpus/languages/{code}.txt")).unwrap();
            for line in text.lines().filter(|line| !line.starts_with('#')) {
                if let Some((query, _)) = line.split_once(" | ") {
                    all(&w, query);
                }
            }
        }
    });
}

#[test]
fn repeated_reads_and_choices_keep_overlapping_names_independent() {
    let w = World::new(&["en", "de"]);
    for text in ["5 fl oz + 2 oz", "1 pound + 2 oz", "1 US gallon + 1 pint"] {
        let q = w.query(text);
        let prepared = w.p.analyze(&q).unwrap();
        let original = prepared.read();
        assert_eq!(original, prepared.with_choices(vec![]), "{text}");
        let tree = original.unwrap();
        for word in tree.ambiguous_words {
            for reading in word.options {
                let mut changed = q.clone();
                changed.choices.push(ReadingChoice {
                    span: word.span,
                    reading,
                });
                assert_eq!(
                    prepared.with_choices(changed.choices.clone()),
                    w.p.parse(&changed),
                    "{text}"
                );
                assert_eq!(prepared.read(), w.p.parse(&q), "{text}");
            }
        }
    }
}
