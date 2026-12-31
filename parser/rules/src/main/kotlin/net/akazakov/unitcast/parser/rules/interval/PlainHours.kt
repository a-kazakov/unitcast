package net.akazakov.unitcast.parser.rules.interval

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import java.time.LocalTime

/** Numbers that are times because of what is next to them: whole hours, or minutes after a point. */
internal object PlainHours {
    val oclock = WordRole("oclock")
    private val dayParts = listOf("before-noon", "after-noon", "night").map(::WordRole)
    private const val HALF_DAY = 12
    private const val SECONDS = 86_400
    private val clock = Regex("""(\d|[01]\d|2[0-3])(?:\.([0-5]\d))?""")

    /** The [number] as a time of the whole day, or `null` if there is none. */
    fun of(number: Operand): Operand? = timeOf(number)?.let { operand(it, number.node.span) }

    /** The end of a time that begins at the number [first]. An hour that no other clock has is one of the whole day. */
    fun endAfter(first: Operand, last: Operand): Operand? {
        val start = timeOf(first)?.takeIf { it.hour !in 1..HALF_DAY }
        return if (start == null) null else of(last)
    }

    /**
     * The [number] as the first time after [start] when a clock shows it, perhaps one with twelve hours. A zero in
     * front of the hour is for the whole day, and so is a start that no other clock has.
     */
    fun after(start: Operand, number: Operand): Operand? {
        val from = start.node as TimeOfDay
        val isOfWholeDay = from.isOfWholeDay || (number.node as? NumberLiteral)?.written?.startsWith("0") == true
        val times = timeOf(number)?.let { if (isOfWholeDay) listOf(it) else clockTimes(it) } ?: return null
        return operand(times.minBy { secondsBetween(from.time, it) }, number.node.span)
    }

    /** The time from a number at the token [start] to a time of day behind one of the [words] or a minus. */
    fun read(scope: LiteralScope, start: Int, words: List<WordRole>): List<LiteralMatch> {
        val number = scope.token(start) as? Token.Number
        val time = number?.digits?.let(::timeOf)
        val end = words.firstNotNullOfOrNull { scope.roleAt(start + 1, it)?.end }
            ?: (start + 2).takeIf { (scope.token(start + 1) as? Token.Symbol)?.text == "-" }
        if (time == null || end == null) return emptyList()
        return scope.expressionsAt(end).mapNotNull { match ->
            match.toLiteral { last ->
                (last.node as? TimeOfDay)?.takeIf { scope.context.moments.isBareTime(last) }?.let {
                    val first = if (isOfWholeDay(scope, match.end)) time else timeBefore(it.time, time)
                    scope.context.moments.interval(operand(first, number.span), last)
                }
            }
        }.filter { it.outcome is Outcome.Accepted }
    }

    /** Whether the time before the token [end] has no word for the part of the day, before or after its hour. */
    private fun isOfWholeDay(scope: LiteralScope, end: Int): Boolean {
        val indexes = scope.start..<end
        val isHour = scope.token(end - 1) is Token.Number || indexes.any { scope.roleAt(it, oclock)?.end == end }
        return isHour && indexes.none { index -> dayParts.any { scope.roleAt(index, it) != null } }
    }

    /** The last time before [end] when a clock with twelve hours shows the [time]. */
    private fun timeBefore(end: LocalTime, time: LocalTime): LocalTime =
        clockTimes(time).minBy { secondsBetween(it, end) }

    /** From the [start] to the next [end], which is a day later if they are the same. */
    private fun secondsBetween(start: LocalTime, end: LocalTime): Int =
        Math.floorMod(end.toSecondOfDay() - start.toSecondOfDay() - 1, SECONDS)

    /** The times of a day when some clock shows the [time]; zero is always midnight. */
    private fun clockTimes(time: LocalTime): List<LocalTime> = if (time.hour !in 1..HALF_DAY) {
        listOf(time)
    } else {
        val hour = time.hour % HALF_DAY
        listOf(time.withHour(hour), time.withHour(hour + HALF_DAY))
    }

    private fun operand(time: LocalTime, span: Span): Operand =
        Operand(TimeOfDay(time, zone = null, span), ValueType.TimeOfDay)

    private fun timeOf(number: Operand): LocalTime? =
        (number.node as? NumberLiteral)?.let { timeOf(it.written ?: it.value.toPlainString()) }

    private fun timeOf(digits: String): LocalTime? = clock.matchEntire(digits)?.groupValues?.let { (_, hour, minutes) ->
        LocalTime.of(hour.toInt(), minutes.ifEmpty { "0" }.toInt())
    }
}
