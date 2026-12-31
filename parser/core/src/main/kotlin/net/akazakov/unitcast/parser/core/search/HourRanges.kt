package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.TimeOfDay

/**
 * Finds a minus that may stand in a range of two times, one of them on a clock that shows each number twice a day. Such
 * a range has no answer, so neither of the times may be taken for a duration, whose unit can be the same word.
 */
internal class HourRanges(private val units: UnitReader, private val hour: CatalogUnit) {
    private class Time(val end: Int, val isShifted: Boolean, val isLikely: Boolean)

    /** Whether [left] and [right] are such times, if [lefts] and [rights] are all values that begin where they do. */
    fun isRange(left: Candidate, right: Candidate, lefts: List<Candidate>, rights: List<Candidate>): Boolean {
        val ends = rights.mapNotNull(::timeOf)
        return if (left.value?.type?.isMoment == true) {
            ends.any { it.isShifted } || (ends.isNotEmpty() && timeOf(left)?.isShifted == true)
        } else {
            val first = lefts.mapNotNull(::timeOf).filter { it.covers(left) }
            val last = ends.filter { it.covers(right) }
            first.any { start -> last.any { isRange(start, it) } }
        }
    }

    /** Two amounts are subtracted if the word is more likely a unit there. */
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

    /** Whether the time is the whole [value], perhaps without the word for the [hour]. */
    private fun Time.covers(value: Candidate): Boolean {
        val hours = units.unitsAt(end).filter { unit ->
            unit.value?.expression?.factors.orEmpty().any { it.unit == hour }
        }
        return end == value.end || (isShifted && hours.any { it.end == value.end })
    }
}
