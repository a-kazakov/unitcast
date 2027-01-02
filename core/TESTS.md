# Engine regression tests

Run `cargo test --locked --workspace` here. The two largest sweeps then check a sample:
`quotients_and_conversions_agree_with_signs` and `english_keeps_its_answers_beside_every_language`
take every eighth case of a language, and begin with another one in each language.
`UNITCAST_FULL_SWEEPS=1` checks every case in every language.

These lists map the Kotlin suites to their current checks. The grammar tests use an invented
catalog. Integration tests under `engine/tests` use the same text tables as the application. Their
files are modules of one binary, `tests/all.rs`, except `meaning.rs`.

- [Grammar and word rules](parser/TESTS.md)
- [Tables and vocabulary](catalog/TESTS.md)
- [Numbers](number/TESTS.md), [evaluation](evaluator/TESTS.md) and [conversion](converter/TESTS.md)
- [Answers](engine/tests/ENGINE.md), [values](engine/tests/VALUES.md),
  [names](engine/tests/NAMES.md) and [copying](engine/tests/COPIES.md)
- [Module boundaries](architecture/TESTS.md)

## Cross-module checks

Paths in this table are relative to `engine/tests` unless otherwise indicated.

| Former suite | Current check |
| --- | --- |
| AlternativesTest | `examples.rs` checks every convertible unit with peers and the order of other answers. |
| BoundsTest | `meaning.rs` checks parsing, printing and UTF-16 limits. `support/growth.rs` measures allocations and stack limits. |
| CombinedAnswersTest | `support/combined.rs` lists, requests, retypes and prefers each set of units and checks order through the first combined answer. |
| CorpusTest | `corpus.rs` checks the shared rows, disputes and both clock formats. `meaning.rs` checks printed trees and meanings, and that the words after the last arrow describe the first answer, for every kind of target. |
| NextToEnglishTest | `corpus.rs` checks English beside every other language. |
| OtherReadingsTest | `support/readings.rs` compares each change of reading against a fresh parse. |
| MemoTest | `support/readings.rs` checks unchanged, single and simultaneous choices including overlapping unit names. An Analysis reuses all tokens and lexical alternatives. Search results are local to a choice, so there is no dependency chain to invalidate. `support/growth.rs` checks the work bound. |
| ProductsTest | `examples.rs` checks preferred products, arbitrary zero and electric charge. |
| SpecExamplesTest | `examples.rs` checks ordered answers and multiple targets. |
| WordOfTwoLanguagesTest | `languages.rs` checks language order, usage, local readings, competing words and suffixes. |
| WordSoupTest | `meaning.rs` checks random words, expressions and dates through printing and reparsing. |
| YearsAndMonthsTest | `examples.rs` checks month and year lengths in dates, prices, menus and targets. |
| RatesTextTest | `rates.rs` checks the rate table format. |
| RatesStoreTest | Android keeps the persistence and offline fallback tests in `:rates`. |
| MainTest | `replay/tests/requests.rs` checks streamed requests, fixed context, answer order and error spans. |
| ParityTest | `corpus.rs` checks all 45 search questions and the minimum answer rate. |
| WrittenAnswersTest | `dates.rs` checks named days and local dates. `examples.rs` checks written numbers and combinations of lengths. |
| RomanNumeralsTest | `number/tests/roman.rs` round-trips every supported integer and rejects noncanonical forms. |
| NotationRuleTest | `rules/tests/cases/notation.txt` checks notation targets, literals, conflicts and failures. |

## Formulas of a local model

`engine/tests/formula.rs` checks what the engine gives an app whose platform has a language model: the words of the
instruction can be read in every language, the numbers of a formula are compared with its phrase
(`fixtures/formula_numbers.txt`, the same phrases in each of 15 languages), and 100 phrases in 15 languages with the
recorded outputs of a model end as listed (`fixtures/phrases.txt`). To record another model or instruction, replace the
fourth column and review each change of the last one. Add a phrase to all of these languages or to none.
