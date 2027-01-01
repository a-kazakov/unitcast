# Evaluator checks

The positions are the first lines of test methods at d8b130a0.
The replacements are in [quantities.rs](tests/quantities.rs). Purely numerical assertions
from the same suites are [tested separately](../number/TESTS.md).

| Kotlin suite and methods | Rust test |
|---|---|
| EvaluatorTest 17, 25, 33 | errors_are_local_and_bounded |
| EvaluatorTest 51, 57 and ArithmeticTest 13, 21 | units_and_written_chains, units_of_results |
| ArithmeticTest 28, 37, 48 | affine_scales |
| ArithmeticTest 59, 69, 77 | units_of_results |
| ArithmeticTest 86, 94, 104, 112 | conversions_rates_and_turns |
| SourceUnitsTest 9, 17, 24, 30, 36, 47, 53, 63 | units_of_results, conversions_rates_and_turns |
| FunctionsTest 128, 136, 165 | functions_use_the_written_scale |
| ExactEvaluatorTest 115, 132, 147, 156 | exact_numbers_survive_conversion |
| MomentsTest 25, 51 | calendar_order_and_month_ends |
| MomentsTest, day of a moment or date in a named zone | a_local_day_starts_at_midnight_but_a_date_is_the_same_everywhere |
| MomentsTest 35, 45, 58, 87 | clock_transitions_and_written_times |
| MomentsTest 70, 79, 101 and ScalarTest 93 | differences_and_calendar_bounds |
| LengthsTest 23, 36, 58, 69 | stated_lengths_follow_calendar_context |
| LengthsTest 49, 76, 88 | a_divisor_that_names_a_length_is_a_unit |
