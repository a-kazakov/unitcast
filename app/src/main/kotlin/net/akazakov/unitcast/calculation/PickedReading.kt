package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.units.UnitData

/** The meaning that the user has picked for the word at [start]..[end], in a form that can be stored. */
data class PickedReading(
    val start: Int,
    val end: Int,
    val reading: String,
    /** The user has only seen this meaning. It goes first among those that fit, but it forces nothing. */
    val isDefault: Boolean = false,
) {
    /** One line without tabs. */
    fun encoded(): String = "$start:$end:$reading" + if (isDefault) DEFAULT else ""

    /** Returns `null` if a newer version of the app does not have the unit any more. */
    fun toChoice(): ReadingChoice? = runCatching { ReadingChoice(Span(start, end), readingOf(reading)) }.getOrNull()

    companion object {
        private const val DEFAULT = ":default"

        fun of(span: Span, reading: Reading, isDefault: Boolean = false): PickedReading =
            PickedReading(span.start, span.end, codeOf(reading), isDefault)

        fun decoded(text: String): PickedReading? {
            val parts = text.removeSuffix(DEFAULT).split(':', limit = 3)
            val start = parts[0].toIntOrNull()
            val end = parts.getOrNull(1)?.toIntOrNull()
            if (start == null || end == null || parts.size < 3) return null
            return PickedReading(start, end, parts[2], text.endsWith(DEFAULT))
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

/** What the engine has to know about a user with these [picks], who prefers the units [liked]. */
internal fun optionsOf(answers: Int, picks: List<PickedReading>, liked: Map<String, Double>): Options {
    val (seen, chosen) = picks.partition { it.isDefault }
    return Options(answers, chosen.mapNotNull { it.toChoice() }, liked, seen.mapNotNull { it.toChoice() })
}

/** Before the name of a place. The code of a unit starts with a digit. */
private const val PLACE = '@'

/** `12*dozen-id` style code: the count, then the id and the exponent of each unit. A place has its name. */
private fun codeOf(reading: Reading): String = when (reading) {
    is ZoneReading -> PLACE + reading.name

    is UnitReading ->
        (listOf(reading.count.toString()) + reading.factors.map { "${it.unit.id}^${it.exponent}" }).joinToString("*")
}

private fun readingOf(code: String): Reading {
    if (code.startsWith(PLACE)) return ZoneReading(code.drop(1))
    val parts = code.split('*')
    val factors = parts.drop(1).map { factor ->
        TemplateFactor(UnitData.unit(factor.substringBeforeLast('^')), factor.substringAfterLast('^').toInt())
    }
    return UnitReading(factors, parts.first().toBigDecimal())
}
