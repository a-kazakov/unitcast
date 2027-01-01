#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::*;

fn first_source<'a>(language: &str, text: &'a str) -> &'a str {
    let e = engine(&[language], "en");
    let parsed = e.answer(text, &request(language)).parsed.unwrap();
    parsed.segments[0].source.text(text).unwrap()
}

#[test]
fn a_source_clock_ends_before_the_destination_and_its_question() {
    for (code, text, source) in [
        ("ko", "시애틀 오후 3시는 런던 몇 시", "시애틀 오후 3시"),
        ("ja", "シアトル午後3時はロンドン何時", "シアトル午後3時"),
        ("hy", "Երևանում 15:00 Մոսկվայում", "Երևանում 15:00"),
        ("te", "సియాటిల్ మధ్యాహ్నం 3 గంటలు లండన్ సమయం ఎంత", "సియాటిల్ మధ్యాహ్నం 3"),
    ] {
        assert_eq!(first_source(code, text), source, "{text}");
    }
}

#[test]
fn a_leading_particle_is_outside_a_question_ending_in_a_time_word() {
    for (code, text, source) in [
        ("gu", "અત્યારે લંડનમાં કેટલા વાગ્યા", "લંડનમાં કેટલા વાગ્યા"),
        ("km", "នៅភ្នំពេញម៉ោងប៉ុន្មានហើយ", "ភ្នំពេញម៉ោងប៉ុន្មានហើយ"),
        ("uz", "hozir Tokioda soat necha", "Tokioda soat necha"),
    ] {
        assert_eq!(first_source(code, text), source, "{text}");
    }
}

#[test]
fn a_counted_unit_phrase_can_supply_its_own_magnitude() {
    for (code, text, expected) in [
        ("bs", "za sedmicu dana", "sedmicu"),
        ("hr", "za sat vremena", "sat"),
        ("sl", "čez uro in pol", "uro"),
    ] {
        let parsed = engine(&[code], "en")
            .answer(text, &request(code))
            .parsed
            .unwrap();
        assert_eq!(
            parsed.segments[1].source.text(text),
            Some(expected),
            "{text}"
        );
    }
}

#[test]
fn a_range_opener_does_not_become_part_of_the_hour() {
    for (code, text, expected) in [
        ("sq", "nga 9:00 deri në 17:30", "9:00"),
        ("ro", "de la 9 la ora 17", "9"),
        ("tr", "(saat 9'dan 17'ye kadar) / 11496", "9"),
    ] {
        let parsed = engine(&[code], "en")
            .answer(text, &request(code))
            .parsed
            .unwrap();
        assert_eq!(
            parsed.segments[1].source.text(text),
            Some(expected),
            "{text}"
        );
    }
}
