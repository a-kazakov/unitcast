# Architecture test coverage

The Rust tests in `tests/boundaries.rs` cover the original checks below. Cargo metadata includes build, target-specific and test edges. Typed catalog providers replace classpath discovery. Both source trees and test fixtures are scanned, with a separate literal check for the other production crates.

Android keeps `ModuleGraphTest` in `:architecture-tests`. It checks the real Gradle graph and allowed edges, plus deliberate violations for a missing or unregistered module, a reversed dependency, a dependency on the app in either production or tests, and an Android dependency in the bindings. The catalog also supplies the vocabulary for `android_literals_use_no_unit_or_currency_names`, which scans Kotlin production files and the generated bindings in the Rust test run.

`SourcesTest` in the same module looks for special cases in the app: a class that implements an interface of the platform or holds one of its services, code, composables and texts for a single kind of answer, and a language without one of the files that the others have. Each one needs a line in [the list of allowed differences](../data/test/differences.txt). Every check has a deliberate violation.

| Kotlin test | Current check |
| --- | --- |
| ClassRulesTest · production classes of both parser modules are really imported | `no_rule_knowledge_or_environment_reads` |
| ClassRulesTest · the core does not know the rules | `no_rule_knowledge_or_environment_reads` |
| ClassRulesTest · rules do not know each other or their registry | `no_rule_knowledge_or_environment_reads` |
| ClassRulesTest · the parser does not know Android or the unit data | `no_rule_knowledge_or_environment_reads` |
| ClassRulesTest · the parser is deterministic | `no_rule_knowledge_or_environment_reads` |
| ForbiddenWordsTest · names are found in identifiers, comments and literals, in any case | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · names of several words are found as a whole | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · symbols are found in comments and literals, in their own case | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · a single letter counts only after a number | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · ordinary words are allowed in identifiers and comments, but not in literals | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · ordinary words in the quantities of a comment are found | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · ordinary words in the prose of a comment are allowed | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · context words are allowed everywhere | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · a string template is code, not a currency sign or text | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · other files are text from start to end | `identifiers_comments_literals_and_data` |
| ForbiddenWordsTest · every spelling of a vocabulary is found in literals, comments and text files | `identifiers_comments_literals_and_data` |
| ModuleGraphTest · the build respects the module boundaries | `module_graph` and Android `ModuleGraphTest` |
| ModuleGraphTest · every allowed edge is valid | `module_graph` and Android `ModuleGraphTest` |
| ModuleGraphTest · violation - the parser core depends on the rules | `module_graph` and Android `ModuleGraphTest` |
| ModuleGraphTest · violation - a parser module depends on the unit data | `module_graph` and Android `ModuleGraphTest` |
| ModuleGraphTest · violation - parser tests depend on the unit data | `module_graph` and Android `ModuleGraphTest` |
| ModuleGraphTest · violation - a parser module depends on Android | `module_graph` and Android `ModuleGraphTest` |
| ModuleGraphTest · violation - a module without a policy | `module_graph` and Android `ModuleGraphTest` |
| SourceRulesTest · parser sources are really read | `sources_are_unit_agnostic` |
| SourceRulesTest · the parser names no unit, currency or dimension | `sources_are_unit_agnostic` |
| SourceRulesTest · no module but those with the data names a unit or a currency | `sources_are_unit_agnostic`, `android_literals_use_no_unit_or_currency_names` |
| SourceRulesTest · violation - code that names a unit or a currency | `data_vocabularies`, `android_literals_use_no_unit_or_currency_names` |
| SourceRulesTest · the words that guard the parser include those that hand-written lists missed | `data_vocabularies` |
| SourceRulesTest · the core does not branch on a word | `no_word_branches` |
| SourceRulesTest · violation - unit names in a parser test and its data, next to a clean file of the same name | `sources_are_unit_agnostic` |
| SourceRulesTest · violation - the core branches on a word | `no_word_branches` |
| SourceRulesTest · ordinary code is not a violation | `identifiers_comments_literals_and_data` |
| VocabulariesTest · every data module with content provides its vocabulary | `every_table_contributes` |
| VocabulariesTest · the unit data and every language are data modules | `every_table_contributes` |
| VocabulariesTest · vocabularies are found by type, as an object or a class | `every_table_contributes` |
| VocabulariesTest · violation - a data module has content but no vocabulary | `every_table_contributes` |
