package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.units.UnitData

/** The meaning that the user has picked for the word at [start]..[end], in a form that can be stored. */
data class PickedReading(val start: Int, val end: Int, val reading: String) {
    /** One line without tabs. */
    fun encoded(): String = "$start:$end:$reading"

    /** Returns `null` if a newer version of the app does not have the unit any more. */
    fun toChoice(): ReadingChoice? = runCatching { ReadingChoice(Span(start, end), readingOf(reading)) }.getOrNull()

    companion object {
        fun of(span: Span, reading: UnitReading): PickedReading = PickedReading(span.start, span.end, codeOf(reading))

        fun decoded(text: String): PickedReading? {
            val parts = text.split(':', limit = 3)
            val start = parts[0].toIntOrNull()
            val end = parts.getOrNull(1)?.toIntOrNull()
            return if (start == null || end == null || parts.size < 3) null else PickedReading(start, end, parts[2])
        }
    }
}

/** The picks whose words the user has not touched by changing [before] to [after], at their new places. */
fun List<PickedReading>.keptAfterEdit(before: String, after: String): List<PickedReading> {
    val sameStart = before.commonPrefixWith(after).length
    val sameEnd = before.drop(sameStart).commonSuffixWith(after.drop(sameStart)).length
    val shift = after.length - before.length
    return mapNotNull { pick ->
        when {
            pick.end <= sameStart -> pick
            pick.start >= before.length - sameEnd -> pick.copy(start = pick.start + shift, end = pick.end + shift)
            else -> null
        }
    }
}

/** `12*dozen-id` style code: the count, then the id and the exponent of each unit. */
private fun codeOf(reading: UnitReading): String =
    (listOf(reading.count.toString()) + reading.factors.map { "${it.unit.id}^${it.exponent}" }).joinToString("*")

private fun readingOf(code: String): UnitReading {
    val parts = code.split('*')
    val factors = parts.drop(1).map { factor ->
        TemplateFactor(UnitData.unit(factor.substringBeforeLast('^')), factor.substringAfterLast('^').toInt())
    }
    return UnitReading(factors, parts.first().toBigDecimal())
}
