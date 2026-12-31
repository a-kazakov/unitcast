package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.inUnit
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.TimeOfDay

/**
 * Finds a minus that may stand in a range of two times, so that neither of them may be taken for a duration.
 *
 * If one of them is on a clock that shows each number twice a day, the range has no answer. The unit of a duration can
 * be the same word as that for the hour.
 */
internal class HourRanges(
    private val words: QueryWords,
    private val units: UnitReader,
    private val hour: CatalogUnit,
) {
    private class Time(val end: Int, val isShifted: Boolean, val isLikely: Boolean)

    /**
     * Those of the [rights] that can follow [left] and the minus. The [rights] are all values that begin at [start],
     * and the [lefts] all that begin where [left] does.
     */
    fun withoutDurations(
        left: Candidate,
        lefts: List<Candidate>,
        start: Int,
        rights: List<Candidate>,
    ): List<Candidate> = rights.filterNot { isRange(left, it, lefts, rights) || isConverted(left, lefts, start, it) }

    /** Whether [left] and [right] are such times. */
    private fun isRange(left: Candidate, right: Candidate, lefts: List<Candidate>, rights: List<Candidate>): Boolean {
        val ends = rights.mapNotNull(::timeOf)
        return if (left.value?.type?.isMoment == true) {
            ends.any { it.isShifted } || (ends.isNotEmpty() && timeOf(left)?.isShifted == true)
        } else {
            val first = lefts.mapNotNull(::timeOf).filter { it.covers(left) }
            val last = ends.filter { it.covers(right) }
            first.any { start -> last.any { isRange(start, it) } }
        }
    }

    /** Whether [left] can be a time, and [right] an hour and a unit to which the time between is converted. */
    private fun isConverted(left: Candidate, lefts: List<Candidate>, start: Int, right: Candidate): Boolean =
        words.roleAt(start + 1, inUnit)?.end == right.end &&
            lefts.any { it.end == left.end && it.value?.type == ValueType.TimeOfDay }

    /** Two amounts are subtracted if the word is rather a unit there. */
    private fun isRange(start: Time, end: Time): Boolean =
        start.isShifted != end.isShifted || (start.isShifted && start.isLikely && end.isLikely)

    private fun timeOf(candidate: Candidate): Time? {
        val isLikely = !candidate.evidence.isLastResort
        return when (val node = candidate.value?.node) {
            is TimeOfDay -> Time(candidate.end, node.isShifted, isLikely)
            is Moment -> Time(candidate.end, node.isShifted, isLikely)
            else -> null
        }
    }

    /** Whether the time is all of the [value], if only one of them may have the word for the [hour]. */
    private fun Time.covers(value: Candidate): Boolean =
        end == value.end || (isShifted && (isHour(end, value.end) || isHour(value.end, end)))

    private fun isHour(start: Int, end: Int): Boolean = units.unitsAt(start).any { unit ->
        unit.end == end && unit.value?.expression?.factors.orEmpty().any { it.unit == hour }
    }
}
