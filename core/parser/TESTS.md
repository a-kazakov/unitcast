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
| `TokenizerTest` | parser · token_boundaries, cases/lexing.tsv |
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

### rules / at

- A rate for an amount is one rate on both sides
- A word that also divides does not divide by a price
- The written unit decides if both sides of the rate fit
- The denominator of the rate multiplies
- The numerator of the rate divides
- A rate that a unit implies counts too
- All denominators together count too
- A rate of sums stays a rate
- It binds like a factor and to one phrase
- If both sides match, the unit decides
- An amount is for one of the unit on the left
- A reading that makes a rate goes before an amount for one
- A factor of the left side can match
- The whole left side counts if the last factor does not match
- No side matches
- A day at a time of day is a moment
- A moment has no second time of day
- Nothing after at

### rules / word_order

- A silent word has no meaning
- A half belongs to the unit before it if the next one is the target
- How many of one unit are in another one
- A unit before the time from one moment to another
- The word for the start or the end stands behind it
- One word that divides and converts
- A constant that is also a unit
- Endings and beginnings are cut off a word that nobody knows
- The word for the direction can stand on the other side of the duration
- Percentages in another order
- A discount on either side of the percentage
- A word behind the unit or the amount below the line
- A rate before the amount
- A question for the time in a zone
- An hour with a word
- The word for the hour is also a unit
- An hour with a word before it
- The night has hours of two days
- The time until a moment
- A place before the time
- A day after the week and a year before the month
- Digits with several multiples, and numbers in one word

### rules / by

- Amounts of different kinds are no sides
- It multiplies
- Numbers take the unit at the end of the chain
- Other numbers keep their meaning
- A word that also divides multiplies only sides
- A moment has no sides
- Nothing after by

### rules / numeral_base

- A named base and a numbered one
- Only numbers have digits
- An impossible base
- A base without a number
- A percentage is a number

### rules / adjacent_target

- A unit at the end is a target
- Whatever has a meaning already keeps it
- A unit after a number belongs to it even if that is an error
- A word for a conversion is a unit if it ends the query and fits
- A unit of another dimension is no target
- A number has no unit to convert
- Every other target needs no word either
- A word for hundredths belongs to the number before it
- A percentage is no target without a word

### rules / readings

- The first reading wins if nothing speaks against it
- The dimensions choose another reading
- A word for a quotient and a conversion makes the usual quotient
- A point on a scale has no multiples, so another reading is taken
- The error is that of the first reading
- A price keeps the first reading if it fits
- A reading with which the result needs fewer units is likelier
- A name of several places is an ambiguous word
- One word for several rules
- A unit before a number takes every number

### rules / mixed_number

- A fraction is a number
- A whole number and a fraction
- A denominator of zero is found later
- A division in a chain stays a division
- Two numbers that are not a mixed number
- What binds to the denominator goes first
- A word may join the whole and the part

### rules / percent

- Of multiplies
- Off takes a part or an amount away
- On adds a part
- They bind to the next value only
- A percentage after a sign is a part of the left side
- Percentages add up
- A percentage can be a factor and a target
- Other operands are incompatible
- Nothing after the word
- A percentage is a number inside a function
- A number below one is a part of the base

### rules / shifted_clock

- A duration can still be subtracted

### rules / relative

- A duration after or from a moment
- A duration before a moment
- A duration ago
- A duration ahead
- Whole units longer than that of the clock are counted from the current day
- Anything else is incompatible
- Nothing after the word

### rules / choose

- A number of combinations
- Only numbers can be chosen
- Nothing after choose

### rules / time

- A time alone is today
- Now
- A time in a zone is on the current date there
- A zone is a target
- Timestamps
- Two times of day have a difference without a date
- A minus from an earlier to a later time of day is an interval
- Digits with a colon are a duration where only that fits
- Some forms of a unit say that a time is converted to it
- Digits with a colon for one of a unit are a pace
- Digits with a colon before a duration are a quantity
- A time that does not exist
- A time before other units
- A short offset

### rules / date

- A month and a day
- Digits
- Digits with spaces are a calculation
- Relative days
- Days of the week
- A date and a time
- The iso form
- A date that does not exist covers the whole phrase
- Arithmetic with dates
- Dates are not amounts
- Words that need another word
- A day before its month
- A time before its date

### rules / over

- It cancels a denominator
- It divides if there is nothing to cancel
- Nothing to divide

### rules / conversion

- A unit is a target
- It converts everything on its left
- A unit can have the name of the word
- A reading that fits the target as it is goes first
- A name can end with the word
- An inverse dimension can be converted
- A word that contains a number divides as this amount
- A zone, a percentage and a number base are targets
- A quantity in a quantity divides
- A quantity that cancels a denominator multiplies
- A unit without a number is one of it
- The dimensions differ
- A number is not a target
- Nothing after the word
- A unit without a number is one of it before any conversion
- A unit before an amount of its dimension is the target
- A unit alone is not a value
- A target may be for an amount
- A target for what stands above the line keeps the units below it

### rules / number_word

- Numbers in words
- An article before a multiple
- Digits before a multiple
- Digits, a multiple and the rest in words
- Decimals
- Parts
- A whole number and a part
- A multiple and a part of it
- Words that do not continue the number
- An unfinished number leaves its last word over
- A hyphen with spaces is a minus
- A part of a multiple
- A part after digits

### rules / for

- A rate for an amount is one rate
- It cancels a written denominator
- It cancels an implied denominator
- Nothing to cancel
- Nothing after for
- It divides if there is nothing to cancel
- The reading that cancels goes before one that divides
- A rate on the right cancels too
- The whole left side counts if the last factor does not match

### rules / per

- A unit after per is a part of the unit
- A quantity cancels a written denominator
- A quantity divides if there is nothing to cancel
- An implied denominator is not written
- Two units of one dimension ask for their ratio
- The ratio has the unit on its left
- Two units of different dimensions are not a ratio
- A side without a unit is incompatible
- Nothing after per
- A denominator of the same dimension is cancelled too
- A word with a number in it is no form of an answer
- A slash between two units at the beginning

### rules / into

- It converts
- The dimensions differ
- It never divides
- Nothing after into

### rules / unit_list

- There can be more than two units, in the order of the query
- A word for a conversion is a unit after a sign, or at the end
- A unit that is there twice counts once
- The units decide about each other and about the value
- They keep the units below the line
- A formula goes on with the value
- Units without a constant ratio are incompatible
- One more unit has to follow a sign

### rules / interval

- Times of day
- A whole number before a time of day is an hour
- After an hour of the whole day another one follows
- A unit in the form for a conversion is the target
- Numbers from one to another are hours
- And between two times
- A time before the start is on the next day
- A time with a zone is a moment
- Days and moments
- The phrase is a value
- Amounts have no time between them
- The end is missing
- Another word in the middle

### rules / than

- A part more or less
- An amount more or less
- It binds to the next value only
- The dimensions differ
- Half of the phrase or nothing after it

### rules / article

- Before a unit it is one
- Between two units it divides
- Each before a quantity cancels or divides
- A side without a unit is incompatible
- An article needs a unit
- Nothing after the word

### rules / modulo

- The rest of a division binds like a division
- Both sides have the same dimension
- Nothing after the word

### rules / neighbour

- Descending quantities add up
- The sum is one value
- Other neighbours lack an operator
- A parenthesis after a value lacks an operator
- A word may join them
- A part after the word has the unit before it
- The first unit needs no number before the word
- The word joins nothing else
- A number after a unit has the part of it that is usual
- Only units with one standard are neighbours

### parser / query_parser

- Operators bind as in mathematics
- Words of the language pack are operators
- Units follow a number or its exponent
- A suffix multiplies next to a unit, unless it is a unit of the same kind
- Some units also stand before their number, or only there
- Units have exponents, products and quotients
- A unit after a slash divides everything before it
- The arrow converts the whole value
- Functions check their arguments
- A function without parentheses takes the next value
- A number directly before a constant or a function multiplies it
- Several signs of a factorial are one operator
- Some words only mean a unit next to a quantity of its kind
- A plain number has a unit where only an angle fits
- A number directly after some names is the last argument
- The angle of a function only has a unit where it is a number
- The comma can be a decimal separator
- Errors name the part to blame
- A query that goes on is incomplete

### Rules for calendar questions

- WhichDayRuleTest → rules/tests/cases/today.txt covers the word for the date alone and with a place in either order, adjacent words asking for the time, and a question for the day on either side of a date, which is left out.
- ZoneDifferenceRuleTest → rules/tests/cases/zonedifference.txt covers reversed, joined and adjacent places and a missing second place.
- WrittenAnswersTest → engine/tests/dates.rs checks weekday names, localized round trips, every word for today in every language, local time today and a separate answer for each city of the same name.

### Questions about periods, prices and proportions

- PeriodRuleTest → rules/tests/cases/period.txt checks calendar periods, inferred years, leading and trailing questions and joined words.
- RateRuleTest → rules/tests/cases/rate.txt checks the implied amount, either word order, a target and invalid requests.
- ShareRuleTest → rules/tests/cases/share.txt checks the order of the part and whole, explicit proportions, negative parts, grouping, conversions to a percentage of a whole and intervening silent words.
- ChangeRuleTest → rules/tests/cases/change.txt checks both endpoints, a common unit and an incomplete question.
- ArticleRuleTest, AtRuleTest, ForRuleTest and WordOrderRuleTest extend the corresponding case tables with prices per item, rates with periods and conversions with articles.
