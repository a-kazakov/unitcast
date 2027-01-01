# Parser coverage

The grammar suites in `parser/tests` and `rules/tests` exercise the parser with invented tables. Each case file groups the literal queries by the property they check. A failure specifies both the typed reason and the source text.

| Former test | Rust coverage |
|---|---|
| `FractionTest` | parser · dimensions_and_fractions |
| `QueryParserTest` | parser · cases/query_parser.txt, construction_and_limits, source_spans, angles, notation |
| `DimensionTest` | parser · dimensions_and_fractions |
| `UnitCatalogTest` | parser · scores, construction_and_limits |
| `ParsedLinePrinterTest` | parser · line_format, source_spans, round_trip |
| `AlgebraTest` | parser · cases/query_parser.txt, rules cases for at, percent, date, interval and per |
| `TextFormTest` | parser · token_boundaries |
| `TokenizerTest` | parser · token_boundaries, cases/tokens.tsv |
| `MeaningTest` | parser · notation, cases/meaning.tsv |
| `ContextRulesTest` | rules · rule_registration |
| `ReadingsTest` | rules · cases/readings.txt, choices_and_habits |
| `RoundTripTest` | rules · random, round_trip |
| `TwoLanguagesTest` | rules · competing_languages |
| `WordOrderTest` | rules · cases/word_order.txt |
| `AdjacentTargetRuleTest` | rules · cases/adjacent_target.txt |
| `ArticleRuleTest` | rules · cases/article.txt |
| `AtRuleTest` | rules · cases/at.txt |
| `ByRuleTest` | rules · cases/by.txt |
| `ChooseRuleTest` | rules · cases/choose.txt |
| `ConversionRuleTest` | rules · cases/conversion.txt |
| `DateRuleTest` | rules · cases/date.txt |
| `ShiftedClockTest` | rules · cases/shifted_clock.txt, shifted_ranges |
| `TimeRuleTest` | rules · cases/time.txt |
| `IntervalRuleTest` | rules · cases/interval.txt |
| `IntoRuleTest` | rules · cases/into.txt |
| `ForRuleTest` | rules · cases/for.txt |
| `MixedNumberRuleTest` | rules · cases/mixed_number.txt |
| `ModuloRuleTest` | rules · cases/modulo.txt |
| `NeighbourRuleTest` | rules · cases/neighbour.txt |
| `NumberWordRuleTest` | rules · cases/number_word.txt |
| `NumeralBaseRuleTest` | rules · cases/numeral_base.txt |
| `OverRuleTest` | rules · cases/over.txt |
| `PerRuleTest` | rules · cases/per.txt |
| `PercentRuleTest` | rules · cases/percent.txt |
| `RelativeRuleTest` | rules · cases/relative.txt |
| `ThanRuleTest` | rules · cases/than.txt |
| `UnitListRuleTest` | rules · cases/unit_list.txt, units_and_signs |
