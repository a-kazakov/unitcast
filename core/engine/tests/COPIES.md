# Copy checks

The line numbers refer to methods in the Kotlin tests at d8b130a0. The Rust names refer to
`copies.rs` unless a file is named.

| Kotlin method | Rust test |
|---|---|
| ParsedNamesTest at 618634be, both methods | parsed_names_follow_the_quantity replaces the full-name copy cases removed from AnswerCopyTest |
| AnswerCopyTest 33, 56, 78, 185 | localized_numeric_copies and examples.rs copy_texts_and_time_zone_offsets |
| AnswerCopyTest 88, 113, 132, 144, 157, 195 | order_duplicates_and_plain_minus and localized_numeric_copies |
| AnswerCopyTest 101 | only_formatted_text_keeps_digit_grouping |
| DateCopiesTest 31, 42, 59, 67 | moment_date_and_duration_have_different_copy_formats and examples.rs copy_texts_and_time_zone_offsets |
| LongNumbersTest 40 | examples.rs rounding_and_hundred_digits |
| LongNumbersTest 52, 118, 181 | precise_copies_end_when_the_number_ends and number/tests/text.rs precise_counts_terminate |
| LongNumbersTest 69, 205, 216 | extra_digits_and_the_menu_preview and number/tests/text.rs signs_separators_and_copy_lengths |
| LongNumbersTest 88, 102, 108, 199 | the_menu_offers_only_meaningful_digits |
| LongNumbersTest 128, 156 | jumps_need_a_known_side_of_the_boundary |
| No former suite | every_rounded_number_of_an_answer_has_more_digits, longer_copies_of_recorded_answers_are_read_as_the_same_value, longer_copies_can_be_typed_in_every_language, an_exact_sum_has_no_longer_copy_whatever_its_sign and a_distance_leads_back_to_its_moment |
| LongNumbersTest 224 | the_screen_and_the_precise_copy_round_the_same_value |
| NumberTextTest 14, 22, 28, 36 | number/tests/text.rs precision_follows_what_the_number_counts |
| NumberTextTest 43, 53 | number/tests/text.rs bases_and_places |
