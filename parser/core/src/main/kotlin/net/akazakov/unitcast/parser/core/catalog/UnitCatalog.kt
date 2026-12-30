package net.akazakov.unitcast.parser.core.catalog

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
    /** The dimension of the quantities that can be added to a moment. */
    public val duration: Dimension,
    /** The unit of a plain number inside a trigonometric function. */
    public val angle: CatalogUnit,
) {
    private val spellingsByKey: Map<String, List<Entry>> =
        spellings.map { Entry(phraseKey(it.text), it) }.groupBy { it.key.lowercase() }

    /** The lower-case phrases of all spellings. */
    internal val phrases: Set<String> get() = spellingsByKey.keys

    init {
        val units = spellings.flatMap { it.reading.factors }.map { it.unit }.toSet() + angle
        val regions = spellings.flatMap { it.regions }.toSet() + null
        for (unit in units) {
            for (name in setOf(unit.one, unit.many)) {
                val first = regions.map { find(phraseKey(name), it).firstOrNull()?.reading }
                require(first.all { it == UnitReading(unit) }) { "\"$name\" does not mean the unit $unit first" }
            }
        }
    }

    /**
     * Spellings of the [phrase] by priority. Exactly equal ones come first, then those where case does not
     * matter. Only if there is none, a longer case-sensitive word is accepted in the wrong case.
     */
    internal fun find(phrase: String, region: String?): List<UnitSpelling> {
        val entries = spellingsByKey[phrase.lowercase()] ?: return emptyList()
        val exact = entries.filter { it.key == phrase }
        val similar = entries.filter { it.key != phrase && !it.spelling.caseSensitive }
        val tiers =
            listOf(exact, similar)
                .filter { it.isNotEmpty() }
                .ifEmpty { listOf(entries.filter { it.key.length > 1 }) }
        return tiers
            .flatMap { tier -> tier.map { it.spelling }.sortedBy { it.distanceFrom(region) } }
            .distinctBy { it.reading to it.writtenBefore }
    }

    /** Spellings of this region first, those of other regions last. */
    private fun UnitSpelling.distanceFrom(region: String?): Int = when {
        regions.isEmpty() -> 1
        region in regions -> 0
        else -> 2
    }

    private class Entry(val key: String, val spelling: UnitSpelling)
}
