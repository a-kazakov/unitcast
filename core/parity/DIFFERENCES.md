# Sensible differences

The comparator labels these groups as accepted. It checks the complete result
before applying any exception. Kotlin defects have a separate list in
[OLD-BUGS.md](OLD-BUGS.md).

| Group | Example | Reason |
| --- | --- | --- |
| Rejected expressions | `48831 mis kell on praegu Moskvas` | A number followed by a complete time question without an operator can be rejected at the question or at the unbound place. Neither response contains a value, history or scores. A malformed combination may also leave different suggestions. |
| Ambiguous diagnostics | `1700000000 in UTC` | Without a timestamp marker, a bare number cannot be converted to a zone. In two languages the failure can be an unbound word or an incompatible target. Both must show an error. |
| Price per item | `5 kg at $3 each` | The language guide requires an error. A mass is incompatible with a price per item. The new diagnostic explains that mismatch instead of treating the expression as unfinished. |
| Language evidence | A sentence using words from two languages | The order of entries in the learned language set is immaterial. Both membership and the score and timestamp for each language must agree. |
| Score decay | A language or unit score after a fractional day | Scores may differ by one floating-point step if one equals the correctly rounded result of an independent 80-digit calculation. Answer digits are compared exactly. |
| Parsed source range | `10 pm to 6 am h h` | A repeated target can point to the first occurrence or the whole phrase. Changed ranges must be nested and valid UTF-16. Printed text, highlights, menu anchors, answers and history stay the same. |
| Order of choices | `$30/h for 30m in USD` with Arabic and English | Keep the score order of the alternatives even when context selects minutes. Names, readings and selection agree. |
| Additional choices | `sqrt 16 m^2 in ft` with English and Afrikaans | The connector can also denote a unit. Where both readings work, show both and store the selected default. The answer stays 13.12 ft. A newly recorded connector earns one use. |
| Chained rates | `2 over 2 * 1/3 per 20 eur` | Multiplication and division proceed from left to right. The printed reading gives 1/60 per EUR. Regrouping the entire denominator instead gives 60 EUR. Each changed result is checked against the displayed expression. Incompatible chains may fail. |
| Language evidence from shared words | `20% on 80` with Estonian and English | Accepting one reading during conversion does not count as choosing its language. A fresh query composed of shared spellings can leave both language counters unchanged. |
| Remembering the target | `25 to rad` with English and Czech | Record the selected radian target when it also has another lexical role, preserving the source angle preference and the complete result. |
| Extra alternatives | `80 ar 20% atlaidi` with English and Latvian | Present all viable currency readings in addition to the selected discount. Preserve the existing options and selection. |
| Product notation | `(3 + 4i) ohm in 100M`, `$116/g in usd per 1 ounce` | Factors in a product may commute and a denominator of one can be implicit. The number, physical unit and every copy must be equivalent. |
| Joined expressions | `15% off $89 * a dozen / 4` | Apply the discount to 89 USD and multiply by three for 226.95 USD. Other splices, such as two adjacent function calls, may require explicit grouping or an operator. |
| Generated questions in arithmetic | `15211 + 80 с отстъпка 20%` | A trailing discount can apply to the whole sum. The displayed expression gives 12,232.8. Check the entire answer list by calculating the printed reading independently. |
| Unconnected questions | `100円の20%オフ 1ドルは何円` | Two separate questions joined by a space can require an operator. Neither part alone may fail. |
| Incompatible addition | `50287 + descuento del 20% en 80 €` | A scalar cannot be added to a discounted price. Reject the sum instead of inventing a ratio. |
| Grouping and spelling in generated expressions | `20 pund i kronor` inside a division | Unit names may expand or abbreviate and a product in a denominator can use parentheses. The full result, including precise copies and histories, must be identical. |
| Suggestions after joined questions | `40 h at 8 h/day in days per 50 min at 12 km/h` | A further target may change the grouping of a chain. Only offer units that can be appended. The result and saved state stay identical. |
| Successive angular targets | `arg(-1) s deg` | Reading the last target as degrees gives 180°, as does showing zero arcseconds as part of a combined angle. |
| Long sums | One hundred copies of `$3 each for 5 items` added together | The bounded reader can complete this expression for 1,500.00 USD. The old reader stopped at its complexity limit. |
| Joined intervals | A duration followed by a second question about time | Treat adjacent quantities as an implicit operation where compatible. Check the result against the two durations independently. |
| Meaning of a connector | `5 ft 3 in in cm` | Distinguish the unit from the conversion word by position. A neighbouring word need not offer the same interpretation a second time. Record only choices that remain. |
| Evidence from a connector | `33 rpm in deg/s` with Slovenian and English | The word joining amounts in one language can introduce a conversion in the other. The spelling alone does not establish the language. |
| Bilingual conversions | `1 h 30 min` with Azerbaijani and English | An ordinary English duration remains available even if the second language can read “min” as a number. Compare the answers and copies with the recorded English reading. |
| Bilingual errors | `10 km + 50 min` | An extra language does not make a length and a duration addable. A rejected English expression may keep its English diagnostic. |
| Incomplete target | `5 h to ft+in` | The reader can report the incompatibility before waiting for another term. |
| Prefix case | `1 gallon / 100 sq ft in mm` | Use the written prefix for the target. An alternative that requires an uppercase letter can disappear. |
| Additional target evidence | `5 milja u km` | A target with several lexical roles can store its chosen meaning without a source menu. |
| Repeated currency targets | A conversion followed by a second request for a dollar rate | A generic dollar target can show additional currencies. The original answer must remain first and every additional currency is checked against the supplied rates. |
| Saved units and language scores | `465 GiB in GB` | Reopening an entry may add or retire a default when context resolves a unit. A symbol shared by the active languages need not increase the score of English. Explicit selections survive independently of this evidence. |
| Repeated standards | `(3 h at 40 gal/h) at 6.5 USD/gal` | Selecting imperial gallons in the first rate also resolves the second abbreviation. The total is 780.00 USD. Explicitly choosing US gallons in the price gives 936.74 USD. |
| Conflicting saved scale | `摂氏55348度を華氏に` | The written Celsius prefix gives 99,658.4 °F. A stale default for the suffix cannot override the prefix. Reject an explicit contradictory Fahrenheit selection at the suffix, which the old reader silently ignored. |
| Two currency requests joined in the generated sample | `5000 din u evrima 20% popusta na 800 dinara` | With the stored dinar default, the displayed rate after a 20% discount is 4,000 RSD/EUR. Dividing 800 RSD by it gives 0.20 EUR. The old reading multiplied the amount by the discounted rate. |
| Quantities on either side of a rate | `400 m at 4 min/km`, `3 pounds at 2 usd/lb` | The first answers stay 1.6 min and 6.00 USD. The old English menus hid the inverse calculations. Choosing minutes gives 400 minutes divided by 4 minutes per kilometer, or 100 km. Choosing GBP gives 1.92 lb with the recorded rates. |
| Copying a mixed target | `6.5 K/km * 2 km in K` with Slovenian and English | With K read as kilometers, both the mixed target and the single unit give 13 km. The second row allows copying just 13. Its label names the unit. |
| Names in formulas | `$3/lb in eur` | A denominator can use the singular and a currency can use a code. The answer, menus and copies are identical. |
| Implicit one | `hány gramm a kiló` | The numeral in the parsed line can refer to the article supplying the count. The unit still points to the noun. |
| Generated prices | `91956 غرام ب10 دولار للكيلو` | With a weight and a price per kilo the weight resolves kilo as kilogram. Omit the distance choice. The old alternative added an unwritten price per gram before dividing by kilometers. |
| Products in joined questions | `5 mili kilometrə çevir 100 °F selsiyə` | Reordering two multiplied quantities also reorders the written units. The result, copies and scores of both units agree. |
| Discounts in joined questions | `a 60 km/h 240 km desconto 20% em 80` | Taking 20% off the trip duration gives the same time as taking it off the distance first. A longer expression can leave no appendable units. |
| Currency after a slash | `5 kg at $3/L 5` | A number after L can denote lempiras. The printed line prices five kilograms at 3 USD each and divides by 5 HNL. At the fixed rates the ratio is 80.51594619. The original rejected a number after liters. |
| Function and unit with the same name | `lb 8`, `tg 45 deg` with Romansh | Require parentheses for the function where the spelling can also denote a unit. This prevents prices and speeds from turning into logarithms or trigonometric functions. The unambiguous English tangent and signed sine still take bare arguments. |
| Arithmetic on a grouped quantity | `(37.5 C) / 2` | A temperature cannot be divided by two. Reject the division instead of selecting a charge unit to make it work. The corpus and language rows check that grouping preserves the original reading. |
| Spliced questions | `kolik km je 5 mil za 2 hodiny` | A distance question followed directly by a duration can ask for speed. Five miles in two hours gives 4.02336 km/h. In other splices the words can produce unusual units, such as a product of two durations. See `splices.tsv` for the allowed readings where constituent words change roles. Each one must reproduce all answers and copies in the independent evaluator. A grouped division must always preserve the original operand. |
