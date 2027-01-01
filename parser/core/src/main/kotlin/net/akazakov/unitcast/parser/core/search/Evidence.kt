package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.parser.core.token.Distance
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
    /** The part of the [cost] that is due to the readings of the words, and not to how the sentence is built. */
    private val costOfWords: Int,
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

    /** Whether this only costs more than the [other] one because some word means something else. */
    fun differsInWords(other: Evidence): Boolean =
        costOfWords > other.costOfWords && cost - costOfWords <= other.cost - other.costOfWords

    fun isSameAs(other: Evidence): Boolean = this === other || (
        cost == other.cost && costOfWords == other.costOfWords && chosen == other.chosen && alive == other.alive
        )

    /** The evidence of a candidate that needs both parts. */
    operator fun plus(other: Evidence): Evidence = when {
        this === None -> other
        other === None -> this
        else -> both(other)
    }

    private fun both(other: Evidence) =
        Evidence(cost + other.cost, costOfWords + other.costOfWords, chosen + other.chosen, alive + other.alive)

    /** The evidence of the cheaper one of two equal candidates; this one if the costs are equal. */
    fun or(other: Evidence): Evidence {
        val best = if (other.cost < cost) other else this
        return Evidence(best.cost, best.costOfWords, best.chosen, alive + other.alive)
    }

    companion object {
        val None: Evidence = Evidence(0, 0, BitSet(), BitSet())

        /**
         * What a reading costs at this [distance] from the best one of its word. It also has to read more naturally if
         * it
         * is strange, which is far from what everybody means.
         */
        fun costOf(distance: Distance): Int {
            val strange = if (distance.ofEverybody < Score.FAR) 0.0 else STRANGE_HALF * log2(distance.ofEverybody)
            return (HALF * log2(distance.ofUser) + strange).toInt()
        }

        /** What the result of the whole query costs if it needs this [many] units. */
        fun costOfUnits(many: Int): Int = (-many * HALF * log2(Score.UNIT_OF_RESULT)).toInt()

        fun of(reading: Int, cost: Int): Evidence {
            val readings = BitSet().apply { set(reading) }
            return Evidence(cost, cost, readings, readings)
        }

        /** Of two equally likely ones, the one that begins earlier, at the token [index], comes first. */
        fun of(likelihood: Likelihood, index: Int = 0): Evidence =
            Evidence(likelihood.cost + index, 0, BitSet(), BitSet())

        /** The evidence of a candidate that is only right if there is no other. */
        fun lastResort(): Evidence = Evidence(LAST_RESORT, 0, BitSet(), BitSet())

        /** More than all demotions of a query together. */
        private const val LAST_RESORT = 100_000

        /** What a reading costs whose score is half of the best one of its word. It only decides between readings. */
        private const val HALF = 100

        /** The same for a strange reading, which does not justify an odd sentence. */
        private const val STRANGE_HALF = 4000

        /** Sixteen times: an unlikely reading, for letters in another case, that is not even the first of them. */
        private const val FAR_BEHIND = 4 * STRANGE_HALF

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
