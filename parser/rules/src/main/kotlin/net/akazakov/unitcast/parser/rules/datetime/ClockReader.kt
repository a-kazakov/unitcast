package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import java.math.BigDecimal
import java.time.LocalTime

/** Digits with colons, or an hour with a word that makes it one, up to the token [end]. */
internal class ClockMatch(
    val end: Int,
    private val hours: Int,
    private val minutes: Int,
    /** `null` if there are only two numbers. */
    private val seconds: BigDecimal?,
    /** Hours that the half of the day adds, or `null` if the clock counts the whole day. */
    private val offset: Int?,
    /** Whether there is a word for the hour, so that the digits cannot be a duration. */
    private val hasMark: Boolean,
    /** Whether that word is also a unit, which is the more likely meaning. */
    val isLastResort: Boolean,
) {
    /** Whether the digits can also be a duration. */
    val isDuration: Boolean get() = offset == null && !hasMark

    private val isWithinHour: Boolean get() = minutes < SIXTY && (seconds ?: BigDecimal.ZERO) < SIXTY.toBigDecimal()

    /** Without a fraction of the second; `null` if no clock shows this. */
    val time: LocalTime?
        get() {
            val isPossible = isWithinHour && if (offset == null) hours < HOURS else hours in 1..HOURS / 2
            val hour = if (offset == null) hours else hours % (HOURS / 2) + offset
            return if (isPossible) LocalTime.of(hour, minutes, seconds?.toInt() ?: 0) else null
        }

    /** The number of the first part, with the others as sixtieths; `null` if they are sixty or more. */
    val sixtieths: Fraction?
        get() {
            val rest =
                Fraction.of(minutes, SIXTY) + Fraction.of(seconds ?: BigDecimal.ZERO) / Fraction.of(SIXTY * SIXTY)
            return if (isWithinHour) Fraction.of(hours) + rest else null
        }

    /**
     * The numbers of a duration, the first of which has the [largest] unit and each next one the part of the one before
     * it; `null` if there is no such duration. Two numbers begin with the second unit if the first one is more than a
     * day or if [isShort].
     */
    fun duration(largest: CatalogUnit, isShort: Boolean): List<Pair<BigDecimal, CatalogUnit>>? {
        val numbers = listOfNotNull(hours.toBigDecimal(), minutes.toBigDecimal(), seconds)
        val first = if (seconds == null && (isShort || hours >= HOURS)) largest.part else largest
        val units = generateSequence(first) { it.part }.take(numbers.size).toList()
        return numbers.zip(units).takeIf { isWithinHour && units.size == numbers.size }
    }

    private companion object {
        const val SIXTY = 60
        const val HOURS = 24
    }
}

/** Reads times of day. */
internal class ClockReader(private val scope: LiteralScope) {
    fun read(index: Int): ClockMatch? {
        val before = halfAt(index)
        val start = before?.end ?: index
        return (if (scope.isTight(start + 1, ":")) readColons(start, before) else null) ?: readHour(start, before)
    }

    private fun readColons(index: Int, before: WordMatch<Int>?): ClockMatch? {
        val minutes = scope.tightDigitsAt(index + 2)
        val hours = scope.numberAt(index, 1..MAX_HOUR_DIGITS)
        val seconds = if (scope.isTight(index + 3, ":")) secondsAt(index + 4) else null
        val digits = index + if (seconds == null) 3 else 5
        val mark = scope.roleAt(digits, DateTimeRule.oclock)?.takeIf { scope.unitNamesAt(digits).isEmpty() }
        val end = mark?.end ?: digits
        val half = before ?: halfAt(end)
        return if (hours == null || minutes == null) {
            null
        } else {
            ClockMatch(maxOf(half?.end ?: end, end), hours, minutes, seconds, half?.value, mark != null, false)
        }
    }

    /** An hour with the half of the day or a word after it, which minutes may follow. */
    private fun readHour(index: Int, before: WordMatch<Int>?): ClockMatch? {
        val hours = hoursAt(index) ?: return null
        // The phrase for the half of the day may begin with the word for the hour.
        val mark = scope.roleAt(hours.end, DateTimeRule.oclock)?.takeIf { halfAt(hours.end) == null }
        val minutes = mark?.let { minutesAt(it.end) }
        val end = minutes?.end ?: mark?.end ?: hours.end
        val half = before ?: halfAt(end)
        val isUnit = mark != null && half == null && scope.unitNamesAt(hours.end).isNotEmpty()
        return if (mark == null && half == null) {
            null
        } else {
            val last = maxOf(half?.end ?: end, end)
            ClockMatch(last, hours.value, minutes?.value ?: 0, seconds = null, half?.value, mark != null, isUnit)
        }
    }

    /** Digits or one word for a number. */
    private fun hoursAt(index: Int): WordMatch<Int>? = scope.numberAt(index, 1..2)?.let { WordMatch(index + 1, it) }
        ?: scope.numberWordAt(index)?.takeIf { it.value.kind == NumberWordKind.Unit }
            ?.let { WordMatch(it.end, it.value.value.toInt()) }

    private fun halfAt(index: Int): WordMatch<Int>? = halves.firstNotNullOfOrNull { (role, hour) ->
        scope.roleAt(index, role)?.let { WordMatch(it.end, hour) }
    }

    /** The minutes after the word for the hour: a word for the half of it, or digits that a word may follow. */
    private fun minutesAt(index: Int): WordMatch<Int>? {
        val half = scope.roleAt(index, DateTimeRule.halfPast)?.let { WordMatch(it.end, SIXTY / 2) }
        val number = scope.numberAt(index, 1..2)?.takeIf { it < SIXTY }
        val mark = scope.roleAt(index + 1, DateTimeRule.pastHour)
        return half ?: number?.takeIf { mark != null || scope.numberAt(index, 2..2) != null }
            ?.let { WordMatch(mark?.end ?: (index + 1), it) }
    }

    private fun secondsAt(index: Int): BigDecimal? {
        val number = scope.token(index) as? Token.Number
        return number?.takeIf { !it.spaceBefore && secondsFormat.matches(it.digits) }?.value
    }

    private companion object {
        const val MAX_HOUR_DIGITS = 6
        const val SIXTY = 60
        val secondsFormat = Regex("""\d\d(\.\d{1,9})?""")
        val halves = listOf(DateTimeRule.beforeNoon to 0, DateTimeRule.afterNoon to 12)
    }
}

/** Two digits without a space before them. */
internal fun LiteralScope.tightDigitsAt(index: Int): Int? = numberAt(index, 2..2).takeIf { !token(index).spaceBefore }
