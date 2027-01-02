//! Keep the same inputs for parsing, retyping, grouping and menu choices.
pub fn language_rows(code: &str) -> Vec<(String, String)> {
    let text = std::fs::read_to_string(format!("../data/corpus/languages/{code}.txt")).unwrap();
    let mut rows: Vec<_> = text
        .lines()
        .map(str::trim)
        .filter(|s| !s.is_empty() && !s.starts_with('#'))
        .map(|s| s.split_once('|').unwrap())
        .map(|(q, p)| (q.trim().to_owned(), p.trim().to_owned()))
        .collect();
    assert!(rows.len() >= 25, "{code}");
    for line in include_str!("../../../data/corpus/short_forms.txt").lines() {
        if line.is_empty() || line.starts_with('#') {
            continue;
        }
        let (language, row) = line.split_once(" | ").unwrap();
        if language == code {
            let (query, expected) = row.split_once(" | ").unwrap();
            // languages.rs checks the optional menu column.
            let parsed = expected.split(" | ").next().unwrap();
            rows.push((query.to_owned(), parsed.to_owned()));
        }
    }
    rows
}
