# Cross-module calculation checks

The Kotlin tests at d8b130a0 use the language, rates, clock and time zone of the corpus.
The equivalent tests in `values.rs` use the same input files.

| Kotlin test | Check |
|---|---|
| ValuesTest, every row | `values_and_printed_lines_preserve_dimensions_instants_and_errors` checks dimensions, both components with a relative tolerance of 1e-9, infinities, local times and UTC offsets, Unix timestamps, and which stage produced an error. |
| ValuesTest, printed line | The same test reparses each printed tree with stated calendar lengths and checks the value again, with exact equality. |
| AnswersTest, readable and stated answers | `corpus.rs` checks the returned rows, distinct labels, zero values, stated answers and typing them again. |
| AnswersTest, requested unit | `values_and_printed_lines_preserve_dimensions_instants_and_errors` checks the unrounded value in every explicit single-unit target. |
| ExactFormsTest | `exact_forms_repeat_the_longest_copy_when_typed_again` covers the main answer to each distinct query with an exact form. |
| RoundingTest, all five methods | `rounding_marker_describes_the_whole_answer_but_is_never_copied` checks all 43 displayed answers in `fixtures/rounding.txt`, combined and polar alternatives, the marker inside a phrase, and both standard and precise copies. |
| SubstitutionTest | `measures::substitutions_preserve_the_value_dimension_and_target` combines all 45 phrases with substitutions from eleven kinds of quantities. |
| SeveralUnitsTest | `measures::two_unit_targets_use_whole_larger_units_and_the_remainder` selects pairs with the original random stream, checks both orders, rounding and retyping, and rejects unrelated dimensions. |
