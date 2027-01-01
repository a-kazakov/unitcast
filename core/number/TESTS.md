# Number checks

The source positions below refer to the Kotlin tests at d8b130a0. Each Rust name is a test in this crate.
Checks involving a unit, a calendar, an exchange rate, the tree or a menu also need integration coverage.

| Kotlin test and first lines of its methods | Rust test |
|---|---|
| ArithmeticTest 13 (decimal sum) | finite_decimal_input_is_exact_and_bounded |
| ArithmeticTest 59 (division and powers of zero) | poles_limits_and_indeterminacy, outside_the_domain |
| ScalarTest 34, 44, 53 | complex_arithmetic_is_exact |
| ScalarTest 62, 71, 84 | principal_values_and_scaled_directions |
| ScalarTest 93 (order and counts) | outside_the_domain |
| ScalarTest 103, 126, 141 | poles_limits_and_indeterminacy |
| CombinatoricsTest 11, 20, 31, 37 | counting_is_bounded_by_steps |
| FunctionsTest 86, 97 | all_functions_have_values |
| FunctionsTest 105 | outside_the_domain |
| FunctionsTest 143, 153, 175 | roots_and_long_powers |
| LongMathTest 27, 38, 48, 61 | machine_and_extended_functions_agree |
| ExactEvaluatorTest 57, 71, 84, 147 (angle) | exact_operations_and_inverse_functions, short_forms |
| ExactEvaluatorTest 156 (numbers) | long_or_unknown_forms_are_omitted |
| NumberTextTest (plain, quantities, money, exponents) | precision_follows_what_the_number_counts |
| NumberTextTest (bases and separators) | bases_and_places |
| LongNumbersTest (terminating expansions, powers) | precise_counts_terminate |
| LongNumbersTest (extra places, duplicates, menu and locale) | signs_separators_and_copy_lengths |
| LongNumbersTest (lost digits, jumps) | cancellations_preserve_a_hundred_digits, no_uncertain_jump_is_copied, small_exact_differences_do_decide_jumps |
| ExactAnswerTest (symbolic arithmetic, form size and layout) | short_forms, long_or_unknown_forms_are_omitted |
