# Ranking and presentation checks

The line numbers identify test methods on main at 72627d7a. Ranking checks are in
`tests/order.rs`. Rendering a requested unit, a special number or a point in time happens in
the engine and is checked directly by `engine/tests/support/presentation.rs`.

| Kotlin test | Rust check |
|---|---|
| AnswerScoreTest 36 | each_family_member_can_win |
| ConverterTest 38, 45, 57, 63, 70, 107, 113, 121, 130, 137, 170 | written_and_calculated_have_different_systems |
| ConverterTest 51, 88, 222, 259 | requested_quantities_and_split_units_are_single_answers |
| ConverterTest 77, 88, 99, 130, 165, 179 | local_and_usage_hints_are_scoped_to_compatible_dimensions |
| ConverterTest 145, 153 | rate_answers_preserve_dimensions_and_exchange_powers |
| ConverterTest 179, 195 | starters_count_compound_parts_and_skip_sets |
| ConverterTest 205, 213 | no_duplicate_or_unavailable_rows |
| ConverterTest 222, 259 | combined_forms_need_two_parts_after_carries and split_carries_and_omits_empty_parts |
| ConverterTest 270, 283, 299 | single_numbers_infinity_and_polar_forms |
| MomentAnswersTest 24, 37, 50, 65, 77, 109 | zones_timestamps_and_distances |
| MomentAnswersTest 84, 95 | calendar_days_and_bare_dates |
| Engine LanguagesTest, all four methods | tags_aliases_and_fallback |
| Engine UnitTextTest, all four methods | symbols_and_inflected_words_in_products_and_quotients |
