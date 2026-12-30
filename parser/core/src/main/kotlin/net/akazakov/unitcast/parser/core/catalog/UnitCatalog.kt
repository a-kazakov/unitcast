package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Standing
import net.akazakov.unitcast.parser.core.token.phraseKey

/**
 * The units that a query may use.
 *
 * The order of the [spellings] is the priority of the readings of an ambiguous word.
 *
 * @throws IllegalArgumentException if a full name of a unit does not mean that unit first. The parsed line
 *   prints full names, so such a line would not have the meaning of the query.
 */
public class UnitCatalog(
    spellings: List<UnitSpelling>,
    /** The unit of the first number of a duration with colons. The next one has its [CatalogUnit.part], and so on. */
    public val clock: CatalogUnit,
    public val angles: AngleUnits,
) {
    private val spellingsByKey: Map<String, List<Entry>> =
        spellings.map { Entry(phraseKey(it.text), it) }.groupBy { it.key.lowercase() }

    /** The dimension of the quantities that can be added to a moment. */
    public val duration: Dimension get() = clock.dimension

    /** The lower-case phrases of all spellings. */
    internal val phrases: Set<String> get() = spellingsByKey.keys

    init {
        val units = spellings.flatMap { it.reading.factors }.map { it.unit }.toSet() + angles.all
        val regions = spellings.flatMap { it.regions }.toSet() + null
        for (unit in units) {
            for (name in setOf(unit.one, unit.many).filterNot { hasOnlyMeaning(phraseKey(it), UnitReading(unit)) }) {
                val first = regions.map { find(phraseKey(name), it).firstOrNull()?.reading }
                require(first.all { it == UnitReading(unit) }) { "\"$name\" does not mean the unit $unit first" }
            }
        }
    }

    /** Settles almost every name at once: the user waits for the catalog, and [find] is slow for thousands of them. */
    private fun hasOnlyMeaning(key: String, reading: UnitReading): Boolean {
        val entries = spellingsByKey[key.lowercase()].orEmpty()
        return entries.any { it.key == key } && entries.all { it.spelling.reading == reading }
    }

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
        val (exact, others) = spellingsByKey[phrase.lowercase()].orEmpty().partition { it.key == phrase }
        val (second, usual) = exact.partition { it.spelling.standing == Standing.Second }
        val likely = others.filter { it.spelling.standing != Standing.Rare }
        val guessed = likely.ifEmpty { if (exact.isEmpty()) others else emptyList() }
        return listOf(usual, second, guessed.filter { it.mayChangeCase }.sortedBy { it.isSymbol })
            .flatMap { tier ->
                val ordered = tier.sortedBy { it.spelling.distanceFrom(region) }
                val name = ordered.firstOrNull()?.takeIf { it.isFullName }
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

        /** Whether the parsed line writes the reading like this. */
        val isFullName: Boolean
            get() = spelling.reading.factors.singleOrNull()?.unit.let { unit ->
                unit != null && spelling.reading == UnitReading(unit) &&
                    key in setOf(unit.one, unit.many).map(::phraseKey)
            }
    }
}
