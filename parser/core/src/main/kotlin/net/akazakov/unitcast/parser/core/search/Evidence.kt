package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Reason
import java.util.BitSet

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

        fun of(reading: Int, cost: Int): Evidence {
            val readings = BitSet().apply { set(reading) }
            return Evidence(cost, readings, readings)
        }

        /** The evidence of a candidate that is only right if there is no other. */
        fun lastResort(): Evidence = Evidence(LAST_RESORT, BitSet(), BitSet())

        /** More than all demotions of a query together. */
        private const val LAST_RESORT = 100_000

        private operator fun BitSet.plus(other: BitSet): BitSet =
            if (this === other) this else (clone() as BitSet).also { it.or(other) }
    }
}

/** Of several failures the one with the lowest number explains the query best. */
internal val Reason.precedence: Int
    get() = when (this) {
        Reason.UnknownWord -> 0
        Reason.TooComplex -> 1
        Reason.Incomplete -> 2
        Reason.InvalidNumber -> 3
        Reason.AmbiguousRate -> 4
        Reason.Syntax -> 5
        Reason.MissingOperator -> 6
        Reason.IncompatibleUnits -> 7
    }
