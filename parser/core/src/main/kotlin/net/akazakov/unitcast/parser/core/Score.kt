package net.akazakov.unitcast.parser.core

/**
 * The one measure of every preference, in uses: what everybody usually means or wants, as if it had been used a little
 * already, and how often this user has lately used it, times the hints. The highest score goes first; equal ones keep
 * the order of the data.
 */
public object Score {
    /** The first candidate of the data counts as if it had been used so often, the next ones a half, a third. */
    private const val START = 3.0

    /** The letters of the query are those of the word, but in another case. */
    public const val ANOTHER_CASE: Double = 0.5

    /** The data mark this meaning of a word as an unlikely one. */
    public const val UNLIKELY: Double = 0.25

    /** Another word of the query says so. It decides whatever the user usually does. */
    public const val SAID: Double = 1000.0

    /** Each unit that the result of the query has with this meaning of a word. */
    public const val UNIT_OF_RESULT: Double = 0.6

    /** How many times smaller than the best score that of a reading may be before it makes the sentence unusual. */
    public const val FAR: Double = 5.0

    /** What the word meant when the user saw the same text before. */
    public const val SEEN: Double = 1_000_000.0

    /** [position] in the data, 0 for the first and for what is local, `null` for what the data does not offer. */
    public fun of(position: Int?, uses: Double): Double = uses + if (position == null) 0.0 else START / (1 + position)

    /** The [candidates] of the data in which each local one has the place of the first one that [measures] the same. */
    public fun <T> localFirst(candidates: List<T>, isLocal: (T) -> Boolean, measures: (T) -> Any): List<T> =
        candidates.filter(isLocal).asReversed().fold(candidates) { all, local ->
            val place = all.indexOfFirst { measures(it) == measures(local) }
            val others = all - local
            others.take(place) + local + others.drop(place)
        }

    /** The [candidates], given in the order of the data, by their scores after so many uses. */
    internal fun <T> ranked(candidates: List<T>, usesOf: (T) -> Double): List<T> = candidates.withIndex()
        .sortedByDescending { (place, candidate) -> of(place, usesOf(candidate)) }.map { it.value }
}
