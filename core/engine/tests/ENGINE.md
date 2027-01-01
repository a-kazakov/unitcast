# Engine behavior checks

The examples in `engine.rs` use the original fixed instant, Pacific zone and two non-base exchange rates. The button checks in `buttons.rs` and `support/catalog_buttons.rs` verify edits through the answer API and every catalog spelling.

| Kotlin EngineTest | Rust check |
| --- | --- |
| an answer comes with the parsed line and its spans | `menus_and_spans` |
| another reading of a word can be chosen | `menus_and_spans` |
| a dollar is the local one | `local_and_preferred_units` |
| the number of answers and the favourites are up to the caller | `local_and_preferred_units` |
| the units of a target count once each, in the query and in the answer | `combined_units_and_numeric_spans` |
| a set of units is no unit that a button can type | `combined_units_and_numeric_spans` |
| the numbers of several units are written as in the locale | `localized_units_and_lengths` |
| an answer says where the numbers of its amounts are | `combined_units_and_numeric_spans` |
| an answer in several units has their symbols, whatever these mean to the user alone | `versioned_symbols` |
| a target is the only answer | `explicit_targets_and_clocks` |
| a clock with 24 hours is everywhere, and its line gives the same answers | `explicit_targets_and_clocks` |
| a fraction of a second is nowhere | `calendar_precision` |
| nautical miles are the second reading of nm | `menus_and_spans` |
| the parsed line states what the value relies on | `printed_assumptions` |
| a rate of one dimension is not a plain number | `rates_and_dimensions` |
| a letter after the degrees is the scale | `rates_and_dimensions` |
| a length has the decimal separator of the locale | `localized_units_and_lengths` |
| each answer in months, years or so says how long they are, also next to their full name | `printed_assumptions` |
| a sum of several currencies is in the first of them | `rates_and_dimensions` |
| an inverse function returns an angle | `preferred_angles` |
| an amount in several units is also shown in one of them | `least_written_part` |
| the user decides about the unit of an angle that the query leaves open | `preferred_angles` |
| an angle without a unit is in the same one whatever its number is | `preferred_angles` |
| a unit that people use is not hidden by another one that only moves the decimal point | `rates_and_dimensions` |
| an angle without a unit can be in every unit of angles, but only once in those of the same size | `angle_choices` |
| of units of the same size the menu of an angle has the one that is used more, or that is chosen | `angle_choices` |
| an answer has the symbol of its unit, whatever this is the symbol of without the query | `localized_units_and_lengths`, `rates_and_dimensions` |
| a target with several meanings names them only if two answers have the same unit | `versioned_symbols` |
| the unit of an answer says which version it is, and this is the one that the word means to the user | `versioned_symbols`, `preferred_angles` |
| every unit of angles can become the usual one of a user | `angle_choices` |
| the unit that an angle leaves open is none that has the same number as the target | `explicit_and_inferred_angles` |
| an ambiguous word in a target of several units keeps its power | `retyping_ambiguous_lines` |
| a compound unit can be a local one like any other | `local_and_preferred_units` |
| a difference of two moments stays in the unit in which the calendar counts it | `calendar_precision` |
| the whole line that is typed again has the same answer | `retyping_ambiguous_lines` |
| a query from the history keeps the unit of each open angle | `angle_history` |
| the line says in which unit an angle is rounded | `rounded_angles_and_ratios` |
| an angle of a function goes with parts of an angle and with percentages | `rounded_angles_and_ratios` |
| only a picked unit of an open angle is one that the user uses | `explicit_and_inferred_angles` |
| favourites decide between the readings that fit, and unknown ones are ignored | `local_and_preferred_units` |
| the units of the query are stronger than favourites | `local_and_preferred_units` |
| a unit without a numerator is a unit too | `units_of_the_query_and_its_targets`, `buttons::a_button_types_the_right_unit` |
| a ratio is no angle | `rounded_angles_and_ratios` |
| an answer names the units of the query | `units_of_the_query_and_its_targets` |
| an amount without a target converts to the other units of its dimension | `units_of_the_query_and_its_targets`, `buttons::targets_follow_answers_without_changing_the_amount` |
| a unit is typed by its short name unless that means another one | `buttons::a_button_types_the_right_unit` |
| the word of a unit is a target after an amount of its kind | `buttons::a_button_types_the_right_unit` |
| a word with two roles is the unit if it ends the query and fits | `units_of_the_query_and_its_targets` |
| the main answer shows the smallest part that the user wrote | `least_written_part` |
| complex and infinite numbers are written as people type them | `complex_and_infinite` |
| errors have a type and a place | `error_reasons_and_spans` |
| rates matter whenever there is money | `rates_and_dimensions` |
| every kind of answer has its own text | `answer_kinds` |
| a query that is only a date answers how far it is, and this answer can be typed to get the date | `date_and_distance` |

### Corpus ranking

| Kotlin OneScoreTest | Rust check in `tests/support/score.rs` |
| --- | --- |
| the second meaning needs as many uses whatever it is | `second_meanings_share_a_threshold` |
| enough uses bring every unit of every word to the first place, and no word is out of line | `thresholds_of_all_ambiguous_spellings` |
| a simple result is a hint | `a_simple_result_is_a_hint` |
| where a currency is the usual one, it is what its signs and names mean | `local_names_prefer_money_only_among_currencies` |
| a local currency does not go before a unit of another kind | `local_names_prefer_money_only_among_currencies` |
