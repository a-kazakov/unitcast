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
     *
     * The spellings are those of the [languages], all of the first one before those of the next.
     */
    internal fun find(
        phrase: String,
        region: String?,
        preference: Map<Reading, Int> = emptyMap(),
        languages: List<String> = emptyList(),
    ): List<UnitSpelling> {
        val all = spellingsByKey[foldedKey(phrase)].orEmpty()
        val isGuess = all.none { it.key == phrase || it.spelling.standing != Standing.Rare }
        return (listOf(null) + languages)
            .map { language ->
                val known = all.filter { it.spelling.language == language }
                known.filter { it.key == phrase || isGuess || it.spelling.standing != Standing.Rare }
            }
            .filter { it.isNotEmpty() }
            .flatMapIndexed { index, known ->
                ranked(known, phrase, region, preference).map { if (index > 0) it.asLater() else it }
            }
            .distinctBy { it.reading to it.writtenBefore }
    }

    /** The [known] spellings of one language by priority. */
    private fun ranked(
        known: List<Entry>,
        phrase: String,
        region: String?,
        preference: Map<Reading, Int>,
    ): List<UnitSpelling> {
        val (exact, others) = known.partition { it.key == phrase }
        val guessed = others.filter { it.mayChangeCase }
        return (exact.sortedBy { it.spelling.standing } + guessed.sortedBy { it.isSymbol })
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
    }

    /** How sure the meaning of this [entry] is, 0 for the usual one, if [exact] are those with the same case. */
    private fun tierOf(entry: Entry, exact: List<Entry>): Int = when {
        entry !in exact -> 2
        entry.spelling.standing == Standing.Second -> 1
        else -> 0
    }

    /** What the [text] means without a change of the case of its letters. */
    public fun readingsOf(text: String): Set<Reading> {
        val key = phraseKey(text)
        return spellingsByKey[foldedKey(key)].orEmpty().filter { it.key == key }.mapTo(HashSet()) {
            it.spelling.reading
        }
    }

    /** The codes of the languages that have this folded [key] for a unit. */
    internal fun languagesOf(key: String): Set<String> =
        spellingsByKey[key].orEmpty().mapNotNullTo(HashSet()) { it.spelling.language }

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

        /**
         * One letter and a sign could be the beginning of something else, such as a unit and a slash, and two symbols
         * could be two units.
         */
        val mayChangeCase: Boolean =
            !isSymbol || key.length == 1 || (' ' !in key && key.count(Char::isLetter) > 1)
    }
}
