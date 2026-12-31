package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Score
import java.util.BitSet
import kotlin.math.log2

/**
 * Which readings of ambiguous words a candidate uses. Each reading of each word has a number.
 *
 * Instances are immutable: every operation copies the sets.
 */
internal class Evidence private constructor(
    /** Grows with every reading that is not the first one of its word. The cheapest candidate wins. */
    val cost: Int,
    /** The readings of the cheapest way to get this candidate. */
    val chosen: BitSet,
    /** The readings of all ways to get it. */
    val alive: BitSet,
) {
    val isLastResort: Boolean get() = cost >= LAST_RESORT

    /** Whether this evidence of a longer text needs a last resort that the [shorter] one does not need. */
    fun isUnlikelyAfter(shorter: Evidence): Boolean = cost - shorter.cost >= LAST_RESORT

    /** Whether this is better than the [other] cost for more reasons than the order of the readings of a word. */
    fun isLikelierThan(other: Int): Boolean = other - cost >= Likelihood.PartialConversion.cost

    /** Whether this needs a reading that is far less likely than those of the [other] one. */
    fun isFarBehind(other: Evidence): Boolean = cost - other.cost >= FAR_BEHIND

    /** The evidence of a candidate that needs both parts. */
    operator fun plus(other: Evidence): Evidence = when {
        this === None -> other
        other === None -> this
        else -> Evidence(cost + other.cost, chosen + other.chosen, alive + other.alive)
    }

    /** The evidence of the cheaper one of two equal candidates; this one if the costs are equal. */
    fun or(other: Evidence): Evidence {
        val best = if (other.cost < cost) other else this
        return Evidence(best.cost, best.chosen, alive + other.alive)
    }

    companion object {
        val None: Evidence = Evidence(0, BitSet(), BitSet())

        /**
         * The cost of a reading whose score is this [distance] times smaller than the usual one of the word. One that
         * is
         * far behind needs a better sentence: that much more for each half.
         */
        fun costOfDistance(distance: Double): Int =
            if (distance < Score.FAR) 0 else (HALF_SCORE * log2(distance)).toInt()

        fun of(reading: Int, cost: Int): Evidence {
            val readings = BitSet().apply { set(reading) }
            return Evidence(cost, readings, readings)
        }

        /** Of two equally likely ones, the one that begins earlier, at the token [index], comes first. */
        fun of(likelihood: Likelihood, index: Int = 0): Evidence = Evidence(likelihood.cost + index, BitSet(), BitSet())

        /** The evidence of a candidate that is only right if there is no other. */
        fun lastResort(): Evidence = Evidence(LAST_RESORT, BitSet(), BitSet())

        /** More than all demotions of a query together. */
        private const val LAST_RESORT = 100_000

        /** What a reading costs for each time that the best one of its word has twice its score. */
        private const val HALF_SCORE = 4000

        /** Sixteen times: an unlikely reading, for letters in another case, that is not even the first of them. */
        private const val FAR_BEHIND = 4 * HALF_SCORE

        private operator fun BitSet.plus(other: BitSet): BitSet =
            if (this === other) this else (clone() as BitSet).also { it.or(other) }
    }
}

/**
 * How likely a construct is where one word can divide units and also convert, the most likely one first. The costs from
 * a thousand up are more than the ranks of ambiguous words, and less than a last resort.
 */
internal enum class Likelihood(val cost: Int) {
    /** A conversion into units of the same dimension. */
    Exact(0),

    /** A rate after a word that usually comes before an amount. It only breaks ties. */
    RateForAmount(50),

    /**
     * A quotient that is usually written the other way round. Instead, an amount is multiplied by a rate, and only the
     * product is converted.
     */
    UnusualQuotient(60),

    /** A conversion that only says what to write above the line of a rate. */
    PartialConversion(1000),

    /** A conversion into the inverse dimension. */
    InverseConversion(1500),

    /** Two units that the word divides. */
    JoinedUnits(2000),

    /** A partial conversion into the unit that the value has already, as in five zorks for eight bloops in zorks. */
    SameUnits(2500),

    /** A reading a word has only for lack of another. */
    SecondReading(3000),

    /** A unit that divides a result of the last choice, instead of being part of the rate before it. */
    DividedFallback(4000),

    /** Two units that the word divides although it could convert one into the other, as in five zorks a zorkage. */
    JoinedSameUnits(10_000),

    /** A calculation that goes on after a conversion. */
    AfterConversion(15_000),

    /** A conversion of a quotient that does not express a rate, or into one unit for each angle that the value does not have. */
    ConversionOfRatio(20_000),

    /** A conversion of what another one has just converted. */
    ChainedConversion(40_000),
}

/** Of several failures the one with the lowest number explains the query best. */
internal val Reason.precedence: Int
    get() = when (this) {
        Reason.UnknownWord -> 0
        Reason.TooComplex -> 1
        Reason.Incomplete -> 2
        Reason.InvalidNumber -> 3
        Reason.Syntax -> 4
        Reason.MissingOperator -> 5
        Reason.IncompatibleUnits -> 6
    }
