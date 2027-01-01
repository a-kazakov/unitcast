#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]

mod support;
use support::{engine, request};

#[test]
fn names_for_money_work_without_a_second_language() {
    for (language, text, key, value) in [
        ("de", "100 Zloty in Euro", "PLN", "22.53"),
        ("es", "800 bahts en euros", "THB", "22.02"),
        ("es", "2 millones de wones en euros", "KRW", "1,407.96"),
        ("ar", "1000 بات باليورو", "THB", "27.52"),
        ("ko", "50스위스프랑을 유로로", "CHF", "54.13"),
    ] {
        let e = engine(&[language], language);
        let result = e.answer(text, &request("en"));
        assert_eq!(result.error, None, "{text}");
        assert_eq!(result.units, [key, "EUR"], "{text}");
        assert_eq!(result.answers[0].number, value, "{text}");
        assert_eq!(result.answers[0].key.as_deref(), Some("EUR"), "{text}");
    }
}
