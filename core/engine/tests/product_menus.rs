#![forbid(unsafe_code)]
#![allow(clippy::unwrap_used, clippy::indexing_slicing)]
mod support;
use support::{engine, request_without_buttons as request};
use unitcast::Pick;

#[test]
fn multiplying_by_a_function_keeps_the_unit_choices_of_its_operand() {
    let engine = engine(&["en"], "en");
    for (query, main, choice, expected) in [
        (
            "1.5m m2 * 5 sec(0)",
            "7.5 km²",
            "5:6:1*minute^1",
            "3.62 days²",
        ),
        (
            "700 MB / 20 Mbps * root(16)",
            "1,120 s",
            "4:6:1*millibar^1",
            "140 mbar·s/Mbit",
        ),
        (
            "700 MB / 20 Mbps * root(16)",
            "1,120 s",
            "4:6:1*megabar^1",
            "140 Mbar·s/Mbit",
        ),
    ] {
        let mut request = request("en");
        let answer = engine.answer(query, &request);
        assert_eq!(answer.answers[0].text, main, "{query}");
        let pick = Pick::decode(choice).unwrap();
        assert!(
            answer.menus.iter().any(|menu| menu.span.start == pick.start
                && menu.span.end == pick.end
                && menu.options.iter().any(|item| item.reading == pick.reading)),
            "{query} missing {choice} in {:?}",
            answer.menus
        );
        request.picks.push(pick);
        let selected = engine.answer(query, &request);
        assert_eq!(selected.answers[0].text, expected, "{query} with {choice}");
    }
}
