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
| Score decay | A single stored language score of 2 after a fractional day | One adjacent floating-point step is allowed only when both scores agree with an independent high-precision calculation to that accuracy. Answer digits are compared exactly. |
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
