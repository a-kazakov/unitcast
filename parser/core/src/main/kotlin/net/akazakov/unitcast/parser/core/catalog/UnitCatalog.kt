package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Standing
import net.akazakov.unitcast.parser.core.token.foldedKey
import net.akazakov.unitcast.parser.core.token.phraseKey

/**
 * The units that a query may use.
 *
 * The order of the [spellings] is the priority of the readings of an ambiguous word.
 * The parsed line consists of full names, so each full name must primarily mean its unit. The language that has the
 * names
 * checks this in its tests.
 */
public class UnitCatalog(
    spellings: List<UnitSpelling>,
    /** The unit of the first number of a duration with colons. The next one has its [CatalogUnit.part], and so on. */
    public val clock: CatalogUnit,
    public val angles: AngleUnits,
) {
    private val spellingsByKey: Map<String, List<Entry>> =
        spellings.map { Entry(phraseKey(it.text), it) }.groupBy { foldedKey(it.key) }

    /** What single units measure. */
    internal val dimensions: Set<Dimension> by lazy {
        spellings.mapNotNullTo(HashSet()) { it.reading.factors.singleOrNull() }.filter { it.exponent == 1 }
            .mapTo(HashSet()) { it.unit.dimension }
    }

    /** The dimension of the quantities that can be added to a moment. */
    public val duration: Dimension get() = clock.dimension

    /** The dimensions below the line of the units that hide a quotient. They rarely stand above it. */
    internal val usualDenominators: Set<Dimension> by lazy {
        spellings.flatMap { it.reading.factors }.mapNotNull { it.unit.rate }
            .filterNot { it.written }.mapTo(HashSet()) { it.denominator }
    }

    /** The phrases of all spellings in the form in which they are compared. */
    internal val phrases: Set<String> get() = spellingsByKey.keys

    /**
     * Spellings of the [phrase] by priority. The case of the letters is a hint: those in exactly this case come first,
     * but the same letters in every other case follow them. Spellings that nobody expects from a word in another case
     * are left out if there is anything else.
     *
     * Of spellings that are equally exact, those with a [preference] come first, the smallest number before the others,
     * and then those of the [region]. But a full name keeps its meaning, because the parsed line consists of full
     * names.
     */
    internal fun find(
        phrase: String,
        region: String?,
        preference: Map<Reading, Int> = emptyMap(),
    ): List<UnitSpelling> {
        val (exact, others) = spellingsByKey[foldedKey(phrase)].orEmpty().partition { it.key == phrase }
        val likely = others.filter { it.spelling.standing != Standing.Rare }
        val guessed = likely.ifEmpty { if (exact.isEmpty()) others else emptyList() }.filter { it.mayChangeCase }
        return (exact.sortedBy { it.spelling.standing } + guessed.sortedBy { it.isSymbol })
            .sortedBy { it.spelling.isLater }
            .groupBy { tierOf(it, exact) }.toSortedMap().values
            .flatMap { tier ->
                val ordered = tier.sortedBy { it.spelling.distanceFrom(region) }
                val name = ordered.firstOrNull()?.takeIf { it.spelling.isName }
                val rest = ordered - setOfNotNull(name)
                listOfNotNull(name) + rest.sortedWith(
                    compareBy(
                        { preference[it.spelling.reading] ?: preference.size },
                        { it.spelling.distanceFrom(region) },
                    ),
                )
            }
            .map { it.spelling }
            .distinctBy { it.reading to it.writtenBefore }
    }

    /**
     * How sure the meaning of this [entry] is, 0 for the usual one, if [exact] are those with the same case. A word of
     * a less important language is no surer than the same letters of another one.
     */
    private fun tierOf(entry: Entry, exact: List<Entry>): Int {
        val spelling = entry.spelling
        return when {
            entry !in exact -> 2
            spelling.isLater -> exact.filterNot { it.spelling.isLater }.maxOfOrNull { tierOf(it, exact) } ?: 2
            spelling.standing == Standing.Second -> 1
            else -> 0
        }
    }

    /** Whether some unit with the folded name [key] may come after its number. */
    internal fun isAfterNumber(key: String): Boolean = spellingsByKey[key].orEmpty().any { it.spelling.writtenAfter }

    /** Spellings of this region first, those of other regions last. */
    private fun UnitSpelling.distanceFrom(region: String?): Int = when {
        regions.isEmpty() -> 1
        region in regions -> 0
        else -> 2
    }

    private class Entry(val key: String, val spelling: UnitSpelling) {
        /** Whether the case of the letters has a meaning. */
        val isSymbol: Boolean = spelling.caseSensitive

        /** One letter and a sign could be the beginning of something else, such as a unit and a slash. */
        val mayChangeCase: Boolean = !isSymbol || key.length == 1 || key.count(Char::isLetter) > 1
    }
}
