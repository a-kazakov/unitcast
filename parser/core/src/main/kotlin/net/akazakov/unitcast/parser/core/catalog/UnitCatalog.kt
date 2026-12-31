package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.parser.core.token.Priorities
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
     * Spellings of the [phrase] with their scores, the best one first. In each language the place in the data counts:
     * the spellings with the same case come first, and of those the local ones.
     */
    internal fun find(
        phrase: String,
        priorities: Priorities,
        weights: Map<String, Double>,
    ): List<Scored<UnitSpelling>> {
        val all = spellingsByKey[foldedKey(phrase)].orEmpty().filter { it.key == phrase || it.mayChangeCase }
        return (listOf(null) + weights.keys)
            .flatMap { language ->
                val known = all.filter { it.spelling.language == language }
                    .sortedWith(compareBy({ it.key != phrase }, { it.spelling.isUnlikely }))
                val readings = localFirst(known, priorities).map { it.spelling.reading }.distinct()
                known.map { (key, spelling) ->
                    val hints = (weights[language] ?: 1.0) *
                        (if (key == phrase) 1.0 else Score.ANOTHER_CASE) *
                        (if (spelling.isUnlikely) Score.UNLIKELY else 1.0)
                    val place = readings.indexOf(spelling.reading)
                    val uses = priorities.usesOf(spelling.reading)
                    Scored(spelling, Score.of(place, uses) * hints, Score.of(place, uses = 0.0) * hints)
                }
            }
            .sortedByDescending { it.score }
            .distinctBy { it.value.reading to it.value.writtenBefore }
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

    /** The [known] entries in which each local one takes the spot of the first one that measures the same. */
    private fun localFirst(known: List<Entry>, priorities: Priorities): List<Entry> =
        known.filter { it.spelling.isLocal(priorities) }.asReversed().fold(known) { all, entry ->
            val place = all.indexOfFirst { it.measure == entry.measure }
            val others = all - entry
            others.take(place) + entry + others.drop(place)
        }

    private fun UnitSpelling.isLocal(priorities: Priorities) =
        reading in priorities.local || priorities.region in regions

    private data class Entry(val key: String, val spelling: UnitSpelling) {
        /** What it measures. */
        val measure = spelling.reading.factors.map { it.unit.dimension to it.exponent }

        /**
         * One letter and a sign could be the beginning of something else, such as a unit and a slash, and two symbols
         * could be two units.
         */
        val mayChangeCase: Boolean =
            !spelling.caseSensitive || key.length == 1 || (' ' !in key && key.count(Char::isLetter) > 1)
    }
}

/** A [value] with its [score], and the one that it has for [everybody], without the uses of this user. */
internal class Scored<T>(val value: T, val score: Double, val everybody: Double)
