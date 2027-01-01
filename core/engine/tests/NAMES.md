# Names and typing tests

The catalog tests check spelling generation. These tests read the same spellings through the parser, the engine and the text edits offered by a button. The exceptions to the language checks come from the original CLDR cases.

| Kotlin test | Rust test |
| --- | --- |
| PrintedNamesTest · every name of a unit means this unit | `names::printed_names_and_symbols` |
| PrintedNamesTest · every name of a unit in CLDR can mean this unit | `names::printed_names_and_symbols` |
| PrintedNamesTest · every unit has a spelling that no habit gives another meaning | `names::printed_names_and_symbols` |
| PrintedNamesTest · every symbol of a unit can mean this unit | `names::printed_names_and_symbols` |
| PrintedNamesTest · no symbol means another unit for the same quantity, wherever the user is | `names::printed_names_and_symbols` |
| PrintedNamesTest · every name of a currency can mean this currency | `names::printed_names_and_symbols` |
| ShownUnitsTest · the unit of every answer means the same unit if it is typed, or something else than it measures | `buttons::tests::distinct_labels_and_readable_symbols` |
| ShownUnitsTest · no two answers to a query look the same | `buttons::tests::distinct_labels_and_readable_symbols` |
| VersionsTest · an answer has the version of a unit that its plain word means to the user | `names::abbreviations_and_versions` |
| CurrenciesTest · every currency has a rate and is read by its code on both sides of the number | `names::currencies_in_use` |
| CurrenciesTest · every sign and short name is read as its currency or offers it | `names::currencies_in_use` |
| ButtonsTest · after a number the button of every unit is that unit | `buttons::tests::all_catalog_and_compound_buttons` |
| ButtonsTest · after an amount the button of every unit converts to it | `buttons::tests::all_catalog_and_compound_buttons` |
| ZoneRoundTripTest · the name that the line shows for every place can be parsed | `names::every_place_and_time_zone` |
| ZoneRoundTripTest · every place that is offered for a name has a name of its own | `names::every_place_and_time_zone` |
| ZoneRoundTripTest · the zone of every user can be printed and parsed | `names::every_place_and_time_zone` |
| LanguagesTest · the queries mean what the file says | `corpus::all_language_rows_and_localized_round_trips` |
| LanguagesTest · the parsed line and the answers can be typed in their own language | `corpus::all_language_rows_and_localized_round_trips` |
| LanguagesTest · a usual abbreviation means the same in every language | `names::abbreviations_and_versions` |
| LanguagesTest · of two active languages the first one decides about a word of both | `names::language_order_and_writing_systems` |
| LanguagesTest · the s after km is an hour in Turkish | `names::language_order_and_writing_systems` |
| LanguagesTest · mil is the plural of miles in Polish, and no thousand | `names::language_order_and_writing_systems` |
| LanguagesTest · Japanese is read in all its ways of writing | `names::language_order_and_writing_systems` |
| LanguagesTest · another language takes no place away from an English name | `names::language_order_and_writing_systems` |
| UnitRowTest · where a unit is expected the row has the best units, the same for all digits | `buttons::starters_and_edits` |
| UnitRowTest · a unit moves forward with its uses, as everywhere | `buttons::starters_and_edits` |
| UnitRowTest · only units of a history count | `buttons::starters_and_edits` |
| UnitRowTest · after an amount the row has the units that it converts to, without its own | `buttons::targets_follow_answers_without_changing_the_amount` |
| UnitRowTest · a set of units has no button | `buttons::targets_follow_answers_without_changing_the_amount` |
| UnitRowTest · an amount that has none of the known units gets those of its answers | `buttons::targets_follow_answers_without_changing_the_amount` |
| UnitRowTest · a unit that would change the calculation is not offered | `buttons::targets_follow_answers_without_changing_the_amount` |
| UnitRowTest · there is nothing to offer after a target or a moment | `buttons::targets_follow_answers_without_changing_the_amount` |
| UnitRowTest · in the middle of a word the row stays | `buttons::starters_and_edits` |
| UnitRowTest · the region decides what is there before any use | `buttons::starters_and_edits` |
| EngineTest · a unit without a numerator is a unit too | `buttons::a_button_types_the_right_unit`, `buttons::targets_follow_answers_without_changing_the_amount` |
| EngineTest · an amount without a target converts to the other units of its dimension | `buttons::a_button_types_the_right_unit`, `buttons::targets_follow_answers_without_changing_the_amount` |
| EngineTest · a unit is typed by its short name unless that means another one | `buttons::a_button_types_the_right_unit`, `buttons::targets_follow_answers_without_changing_the_amount` |
| EngineTest · the word of a unit is a target after an amount of its kind | `buttons::a_button_types_the_right_unit`, `buttons::targets_follow_answers_without_changing_the_amount` |
| WordOfTwoRolesTest · a chain of words for quotients and conversions means the same as with signs | `roles::quotients_and_conversions_agree_with_signs` generates all templates from each language's data |
| WordOfTwoRolesTest · percentage questions with a sign or a word | `roles::percentage_questions` checks every language against the same quotient |
| WordOfTwoRolesTest · pi, which is also a foot in French, means the same as its sign | `roles::constant_or_length` uses the formulas from `fixtures/pi.txt` |
| LocalCurrencyTest · without a history the local currency is the first answer and the first button, and the others stay | `android::local_first_keeps_every_other_choice` |
| LocalCurrencyTest · an amount in the local currency has the usual answers | `android::local_first_keeps_every_other_choice` |
| LocalCurrencyTest · a few uses of another currency are worth more than the country | `android::repeated_uses_outweigh_the_region` |
| LocalCurrencyTest · two uses of the currency that everybody means first are worth more than the country | `android::repeated_uses_outweigh_the_region` |
| LocalCurrencyTest · a sign of several currencies means the local one first, and keeps its menu | `android::a_shared_sign_keeps_its_menu` |
| EngineCalculatorTest · a button says what its unit is for the scores of now | `android::buttons_disambiguate_for_the_current_scores` |
| ExamplePoolTest · examples in every language and both scripts | `android::examples_have_the_right_answer_in_every_language` |
