# Catalog test map

Rust tests are in `tests/`. The English spelling checks use the original collision tables.

| Kotlin test | Rust test |
|---|---|
| KnownFactorsTest · sizes agree with the definitions | `units::independent_definitions` |
| KnownFactorsTest · temperatures agree at their fixed points | `units::independent_definitions` |
| KnownFactorsTest · a mile for each gallon is the inverse of 235 liters for 100 kilometers | `units::independent_definitions` |
| KnownFactorsTest · sixty revolutions in a minute are one hertz | `units::independent_definitions` |
| KnownFactorsTest · a currency without a rate has no size | `units::independent_definitions` |
| UnitDataTest · every id is used once | `units::consistent_units` |
| UnitDataTest · every unit has a positive size | `units::consistent_units` |
| UnitDataTest · a factor that refers to other units has the dimension of the unit | `units::formulas_agree_with_dimensions` |
| UnitDataTest · every unit of angles without a prefix is one that an open angle can have | `units::consistent_units` |
| UnitDataTest · things that people count are no measures | `units::counted_things_have_no_physical_measure` |
| UnitDataTest · an implied rate has the dimension of its unit | `units::consistent_units` |
| UnitDataTest · units are ranked by size | `units::consistent_units` |
| UnitDataTest · a prefix multiplies the size | `units::consistent_units` |
| UnitDataTest · only units without a prefix have a length in the calendar | `units::consistent_units` |
| UnitDataTest · the units of a set have one dimension, go from the largest to the smallest and have a key of their own | `units::sets_and_lengths` |
| UnitDataTest · a unit without a fixed length is a unit for each of its lengths, the usual one first | `units::sets_and_lengths` |
| UnitDataTest · keys ignore the order of the factors | `units::consistent_units` |
| UnitDataTest · every dimension has base units of size 1 | `units::consistent_units` |
| EnglishLanguageTest · every function and constant has a name | `language::words_and_calendar` |
| EnglishLanguageTest · no phrase is listed twice with the same meaning | `language::words_and_calendar` |
| EnglishLanguageTest · number words have their values | `language::words_and_calendar` |
| EnglishLanguageTest · months and weekdays have full and short names | `language::words_and_calendar` |
| EnglishLanguageTest · the words of the parsed line are words of the language | `language::words_and_calendar` |
| EnglishLanguageTest · only a thousand needs no unit before the number | `language::words_and_calendar` |
| LanguageFilesTest · the words of all languages have the same keys | `language::language_schema` |
| LanguageFilesTest · every language has all months, days and distances, a date and a time | `language::language_schema` |
| LanguageVocabularyTest · months, weekdays and places are names of the pack | `language::vocabulary` |
| PlacesTest · the names are sorted and written as they are looked up | `places::all_places` |
| PlacesTest · every name is found, and what the parsed line shows means the same clock | `places::all_places` |
| PlacesTest · every name in another language means the place that it was written for | `places::localized_places` |
| PlacesTest · no place has the name of a word of the language | `places::all_places` |
| PlacesTest · accents, dots, hyphens and the spelling of saint do not matter | `places::all_places` |
| PlacesTest · a sign after a name does not belong to it | `places::names_and_qualifiers` |
| PlacesTest · the abbreviation of a state that is also a word needs capitals or a comma | `places::names_and_qualifiers` |
| UnitCollisionTest · only the listed spellings have several readings | `language::intentional_collisions` |
| UnitCollisionTest · only the listed spellings differ from another one in nothing but case | `language::intentional_collisions` |
| UnitWordsTest · units of one dimension have different symbols | `language::unit_forms_and_lengths` |
| UnitWordsTest · a prefix completes the symbol, or the name if there is no symbol | `language::unit_forms_and_lengths` |
| UnitWordsTest · the number decides about the form | `language::unit_forms_and_lengths` |
| UnitWordsTest · the length of a unit is another name for it | `language::unit_forms_and_lengths` |
| UnitWordsTest · a length is the number that people know, and its value decides about the form of the day | `language::unit_forms_and_lengths` |
| UnitWordsTest · the Polish day has a form of its own after a fraction | `language::unit_forms_and_lengths` |
| UnitWordsTest · some compound units have a name | `language::unit_forms_and_lengths` |
| UnitWordsTest · the lines name units that exist | `language::unit_forms_and_lengths` |
| WorldZonesTest · ambiguous abbreviations have the meaning of the specification | `places::names_and_qualifiers` |
| WorldZonesTest · a country has the zone of its capital | `places::names_and_qualifiers` |
| WorldZonesTest · cities come from the time zone database | `places::names_and_qualifiers` |
| WorldZonesTest · the parsed line shows the usual name of a place | `places::names_and_qualifiers` |
| WorldZonesTest · a region after the name decides between places | `places::names_and_qualifiers` |
| WorldZonesTest · a region with several zones shows which one it means | `places::names_and_qualifiers` |
| WorldZonesTest · the first words of a name are a beginning | `places::names_and_qualifiers` |
| WorldZonesTest · the name of a zone names the same zone again | `places::names_and_qualifiers` |
| WorldZonesTest · an offset is a distance from universal time | `places::names_and_qualifiers` |
| WorldZonesTest · the zone of the user has a short name even if other places share it | `places::names_and_qualifiers` |
