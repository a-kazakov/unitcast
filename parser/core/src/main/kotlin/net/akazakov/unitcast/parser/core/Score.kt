package net.akazakov.unitcast.parser.core

import kotlin.math.abs
import kotlin.math.ln

/**
 * The one measure of every preference, in uses: what everybody usually means or wants, as if it had been used a little
 * already, and how often this user has recently used it, times the hints. The highest score comes first; equal ones
 * keep
 * the order of the data.
 */
public object Score {
    /**
     * The first candidate of the data starts as if it had already been used that often, the next ones half, a third.
     */
    private const val START = 3.0

    /** The letters of the query are those of the word, but in another case. */
    public const val ANOTHER_CASE: Double = 0.5

    /** The data mark this meaning of a word as an unlikely one. */
    public const val UNLIKELY: Double = 0.25

    /** Another word of the query indicates it. It decides whatever the user usually does. */
    public const val SAID: Double = 1000.0

    /** Each unit that the result of the query has with this meaning of a word. */
    public const val UNIT_OF_RESULT: Double = 0.6

    /** How many times smaller than the best score that of a reading may be before it makes the sentence unusual. */
    public const val FAR: Double = 5.0

    /** The query calculates with this unit. */
    public const val CALCULATED: Double = 2.0

    /** The unit is not of the system that is asked for: the other one for a written amount, its own for a result. */
    public const val WRONG_SYSTEM: Double = 0.5

    /** The unit only moves the decimal point of a number that is already there, which anybody can do. */
    public const val SHIFTED: Double = 0.125

    /** From here on a number does not read well any more. */
    private const val LONGEST = 3400.0

    /** How fast that gets worse, and with numbers below one: at 0.9 to a fifth, at 0.8 to a twentieth. */
    private const val STEEPNESS = 14

    /**
     * What is left of the logarithm of [readability] among units that only move the decimal point of each other: 0.8
     * of the usual one is as good as 800 of another one, but 0.5 is not.
     */
    public const val AMONG_SHIFTED: Double = 3.0 / STEEPNESS

    /** What the word meant when the user saw the same text before. */
    public const val SEEN: Double = 1_000_000.0

    /** [position] in the data, 0 for the first and for what is local, `null` for what the data does not offer. */
    public fun of(position: Int?, uses: Double): Double = uses + if (position == null) 0.0 else START / (1 + position)

    /**
     * The logarithm of the hint how well this [number] reads: nothing between 1 and [LONGEST], and outside of
     * that a power of how many times it is too small or too large. Zero reads well.
     */
    public fun readability(number: Double): Double =
        if (number == 0.0) 0.0 else STEEPNESS * ln(minOf(1.0, abs(number), LONGEST / abs(number)))

    /**
     * The [candidates] of the data in which each local one takes the spot of the first one that [measures] the same.
     */
    public fun <T> localFirst(candidates: List<T>, isLocal: (T) -> Boolean, measures: (T) -> Any): List<T> =
        candidates.filter(isLocal).asReversed().fold(candidates) { all, local ->
            val place = all.indexOfFirst { measures(it) == measures(local) }
            val others = all - local
            others.take(place) + local + others.drop(place)
        }

    /** The [candidates], given in the order of the data, by their scores after that number of uses. */
    internal fun <T> ranked(candidates: List<T>, usesOf: (T) -> Double): List<T> = candidates.withIndex()
        .sortedByDescending { (place, candidate) -> of(place, usesOf(candidate)) }.map { it.value }
}
