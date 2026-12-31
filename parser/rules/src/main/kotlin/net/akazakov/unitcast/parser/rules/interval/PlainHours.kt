package net.akazakov.unitcast.parser.rules.interval

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import java.math.BigDecimal
import java.time.LocalTime

/** Whole numbers that are hours because of the time of day next to them. */
internal object PlainHours {
    val oclock = WordRole("oclock")
    private val dayParts = listOf("before-noon", "after-noon", "night").map(::WordRole)
    private const val HOURS = 24
    private const val SECONDS = 86_400

    /** The [number] as an hour of the whole day, or `null` if there is none. */
    fun of(number: Operand): Operand? = hourOf(number)?.let { timeOf(LocalTime.of(it, 0), number) }

    /** The [number] as the first time from [start] on when a clock shows it, perhaps one with twelve hours. */
    fun after(start: Operand, number: Operand): Operand? {
        val from = (start.node as TimeOfDay).time.toSecondOfDay()
        val times = hourOf(number)?.let(::clockTimes) ?: return null
        return timeOf(times.minBy { Math.floorMod(it.toSecondOfDay() - from, SECONDS) }, number)
    }

    /** The time from a number at the token [start] to a time of day behind one of the [words] or a minus. */
    fun read(scope: LiteralScope, start: Int, words: List<WordRole>): List<LiteralMatch> {
        val number = (scope.token(start) as? Token.Number)?.takeIf { it.isPlainInteger }
        val hour = number?.value?.let(::hourOf)
        val end = words.firstNotNullOfOrNull { scope.roleAt(start + 1, it)?.end }
            ?: (start + 2).takeIf { (scope.token(start + 1) as? Token.Symbol)?.text == "-" }
        if (hour == null || end == null) return emptyList()
        return scope.expressionsAt(end).mapNotNull { match ->
            match.toLiteral { last ->
                val time = (last.node as? TimeOfDay)?.takeIf { scope.context.moments.isBareTime(last) }?.time
                time?.let { if (isOfWholeDay(scope, match.end)) LocalTime.of(hour, 0) else hourBefore(it, hour) }
                    ?.let { Operand(TimeOfDay(it, zone = null, number.span), ValueType.TimeOfDay) }
                    ?.let { scope.context.moments.interval(it, last) }
            }
        }.filter { it.outcome is Outcome.Accepted }
    }

    /** Whether the time before the token [end] has no word for the part of the day, before or after its hour. */
    private fun isOfWholeDay(scope: LiteralScope, end: Int): Boolean {
        val indexes = scope.start..<end
        val isHour = scope.token(end - 1) is Token.Number || indexes.any { scope.roleAt(it, oclock)?.end == end }
        return isHour && indexes.none { index -> dayParts.any { scope.roleAt(index, it) != null } }
    }

    /** The last time before [end] when a clock with twelve hours shows the [hour]. */
    private fun hourBefore(end: LocalTime, hour: Int): LocalTime =
        clockTimes(hour).minBy { Math.floorMod(end.toSecondOfDay() - it.toSecondOfDay() - 1, SECONDS) }

    /** The times of a day when some clock shows the [hour]; zero is always midnight. */
    private fun clockTimes(hour: Int): List<LocalTime> {
        val half = HOURS / 2
        val hours = if (hour !in 1..half) listOf(hour) else listOf(hour % half, hour % half + half)
        return hours.map { LocalTime.of(it, 0) }
    }

    private fun timeOf(time: LocalTime, number: Operand): Operand =
        Operand(TimeOfDay(time, zone = null, number.node.span), ValueType.TimeOfDay)

    private fun hourOf(number: Operand): Int? =
        (number.node as? NumberLiteral)?.takeIf { it.written != null }?.let { hourOf(it.value) }

    private fun hourOf(number: BigDecimal): Int? = (0..<HOURS).find { it.toBigDecimal().compareTo(number) == 0 }
}
