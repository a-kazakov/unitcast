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
        ("hy", "երեկոյան ժամը 7-ին", "երեկոյան ժամը 7-ին"),
        ("hy", "առավոտյան 8-ին", "առավոտյան 8-ին"),
        ("af", "môre om 15:00 tyd in Londen", "môre om 15:00"),
        (
            "bg",
            "в петък в 20:00 колко е часът в Токио",
            "в петък в 20:00",
        ),
        (
            "pt",
            "às três da tarde que horas são em Nova York",
            "às três da tarde",
        ),
        ("ko", "시애틀 오후 3시는 런던 몇 시", "시애틀 오후 3시"),
        ("ja", "シアトル午後3時はロンドン何時", "シアトル午後3時"),
        ("hy", "Երևանում 15:00 Մոսկվայում", "Երևանում 15:00"),
        ("te", "సియాటిల్ మధ్యాహ్నం 3 గంటలు లండన్ సమయం ఎంత", "సియాటిల్ మధ్యాహ్నం 3"),
        ("ta", "சியாட்டில் மாலை 3 மணி லண்டன் மணி என்ன", "சியாட்டில் மாலை 3 மணி"),
        ("am", "15:00 በቶኪዮ ሰዓት", "15:00 በቶኪዮ ሰዓት"),
        (
            "mn",
            "оройн 8 цагт Улаанбаатарт цаг хэд болж байна",
            "оройн 8 цагт Улаанбаатарт цаг",
        ),
        (
            "sr",
            "sutra u 15:00 koliko je sati u Njujorku",
            "sutra u 15:00 koliko je sati",
        ),
    ] {
        assert_eq!(first_source(code, text), source, "{text}");
    }
}

#[test]
fn only_a_final_destination_can_omit_the_conversion_word() {
    for (code, query, word) in [
        ("en", "now London in Tokyo", "London"),
        ("en", "now New York now New York now", "New"),
        ("en", "London 15:00 Tokyo Seattle", "Tokyo"),
        (
            "hu",
            "mennyi az idő Londonban hány óra van Pécsett",
            "Londonban",
        ),
        ("zh", "西雅图下午3点是伦敦几点 纽约现在几点", "伦敦"),
        (
            "kk",
            "Мәскеу уақытымен 18:00 Астанада Лондонда қазір сағат неше",
            "Астанада",
        ),
    ] {
        let a = engine(&[code], "en").answer(query, &request(code));
        let error = a.error.unwrap();
        assert_eq!(error.reason, unitcast::Reason::UnknownWord, "{query}");
        assert_eq!(error.span.text(query), Some(word), "{query}");
    }
    let en = engine(&["en"], "en");
    for query in ["now in London in Tokyo", "London now Tokyo now"] {
        let line = en.answer(query, &request("en")).parsed.unwrap();
        assert!(
            line.text.ends_with(" → London, United Kingdom → Tokyo"),
            "{line:?}"
        );
    }
}

#[test]
fn an_explicit_conversion_confirms_the_spoken_destination_of_a_clock_question() {
    for (code, query, control) in [
        (
            "ar",
            "15:00 بتوقيت طوكيو كم الساعة في نيويورك",
            "15:00 بتوقيت طوكيو → نيويورك",
        ),
        ("am", "ነገ ከቀኑ 9 ሰዓት ስንት ሰዓት ነው በዱባይ", "ነገ ከቀኑ 9 ሰዓት → ዱባይ"),
        (
            "be",
            "а 7 гадзіне вечара колькі часу ў Нью-Ёрку",
            "а 7 гадзіне вечара → Нью-Ёрку",
        ),
        (
            "cs",
            "ve 3 odpoledne kolik je hodin v Aténách",
            "ve 3 odpoledne → Aténách",
        ),
        (
            "hu",
            "reggel 9-kor Londonban hány óra van most New Yorkban",
            "reggel 9-kor Londonban → New Yorkban",
        ),
        (
            "sr",
            "15:00 po tokijskom vremenu koliko je sati u Čikagu",
            "15:00 po tokijskom vremenu → Čikagu",
        ),
    ] {
        let e = engine(&[code], code);
        let r = request(code);
        let actual = e.answer(query, &r);
        let expected = e.answer(control, &r);
        assert!(!expected.answers.is_empty(), "{control}");
        assert_eq!(actual, expected, "{query}");
    }
}

#[test]
fn a_place_particle_keeps_the_whole_first_time_question_in_its_source() {
    for (code, question, following) in [
        ("kn", "ನ್ಯೂಯಾರ್ಕ್ ನಲ್ಲಿ ಸಮಯ ಎಷ್ಟು", "ಟೋಕಿಯೋದಲ್ಲಿ ಈಗ ಸಮಯ ಎಷ್ಟು"),
        ("te", "లండన్ లో టైం ఎంత", "టోక్యోలో ఇప్పుడు సమయం ఎంత"),
    ] {
        let text = format!("{question} {following}");
        assert_eq!(first_source(code, &text), question);
    }
}

#[test]
fn a_leading_particle_is_outside_a_question_ending_in_a_time_word() {
    for (code, text, source) in [
        ("gu", "અત્યારે લંડનમાં કેટલા વાગ્યા", "લંડનમાં કેટલા વાગ્યા"),
        ("km", "នៅភ្នំពេញម៉ោងប៉ុន្មានហើយ", "ភ្នំពេញម៉ោងប៉ុន្មានហើយ"),
        ("uz", "hozir Tokioda soat necha", "Tokioda soat necha"),
        ("bn", "এখন মুম্বইতে কটা বাজে", "এখন"),
        ("am", "አሁን ኒው ዮርክ ስንት ሰዓት ነው", "አሁን"),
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
        ("sl", "čez teden dni", "čez"),
        ("hr", "prije godinu dana", "prije"),
        ("bs", "prije godinu dana", "prije"),
        ("pl", "za godzinę", "godzinę"),
        ("cs", "za týden", "týden"),
        ("ar", "بعد يومين", "يومين"),
        ("he", "עוד שבועיים", "שבועיים"),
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
fn an_interval_ending_inside_parentheses_is_separate_from_the_target() {
    let e = engine(&["tr"], "en");
    for text in [
        "(1 ocak ile 5 mart arasında kaç gün var) / 38211",
        "(1 ocak'a kaç gün var) / 37019",
    ] {
        let a = e.answer(text, &request("tr"));
        let parsed = a.parsed.unwrap();
        assert_eq!(parsed.segments[2].source.text(text), Some("gün"));
    }
}

#[test]
fn two_places_can_follow_a_clock_even_with_an_explicit_zone_prefix() {
    let e = engine(&["sw"], "en");
    let r = request("sw");
    let text = "10:00 kwenda saa za Tokyo sasa ni saa ngapi London";
    let parsed = e.answer(text, &r).parsed.unwrap();
    assert!(parsed.text.ends_with("Tokyo → London"), "{}", parsed.text);
    assert_eq!(parsed.segments[0].source.text(text), Some("10:00"));
    assert_eq!(parsed.segments[1].source.text(text), Some("London"));
    let simple = e.answer("10:00 kwenda saa za Tokyo", &r);
    assert!(simple.parsed.unwrap().text.ends_with("→ Tokyo"));
}

#[test]
fn a_complete_range_leaves_the_full_spelling_of_the_target() {
    let e = engine(&["tr"], "en");
    for (text, target) in [
        ("09:00-17:00 kaç saat var", "saat var"),
        ("1 ocak ile 5 mart arasında kaç gün var", "gün var"),
        ("19:30 kaç saat kaldı", "saat"),
    ] {
        let parsed = e.answer(text, &request("tr")).parsed.unwrap();
        let last = parsed.segments.last().unwrap();
        assert_eq!(last.source.text(text), Some(target), "{text}");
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

#[test]
fn an_optional_article_after_a_range_marker_is_outside_the_clock() {
    let text = "(damaun a las 15:30) / 25755";
    assert_eq!(first_source("rm", text), "15:30");
}
