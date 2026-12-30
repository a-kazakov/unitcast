package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import java.math.BigDecimal
import java.time.LocalTime

/** Digits with colons, or an hour with a half of the day, up to the token [end]. */
internal class ClockMatch(
    val end: Int,
    private val hours: Int,
    private val minutes: Int,
    /** `null` if there are only two numbers. */
    private val seconds: BigDecimal?,
    /** Hours that the half of the day adds, or `null` if the clock has 24 hours. */
    private val offset: Int?,
) {
    /** Whether the digits can also be a duration. */
    val isDuration: Boolean get() = offset == null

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
     * The numbers of a duration, the first of which has the [largest] unit and each following one a part of the one
     * before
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
        val minutes = if (scope.isTight(index + 1, ":")) scope.tightDigitsAt(index + 2) else null
        val hours = scope.numberAt(index, if (minutes == null) 1..2 else 1..MAX_HOUR_DIGITS)
        val seconds = if (minutes != null && scope.isTight(index + 3, ":")) secondsAt(index + 4) else null
        val end = index + 1 + (if (minutes == null) 0 else 2) + if (seconds == null) 0 else 2
        val half = halves.firstNotNullOfOrNull { (role, hour) ->
            scope.roleAt(end, role)?.let { WordMatch(it.end, hour) }
        }
        return if (hours == null || (minutes == null && half == null)) {
            null
        } else {
            ClockMatch(half?.end ?: end, hours, minutes ?: 0, seconds, half?.value)
        }
    }

    private fun secondsAt(index: Int): BigDecimal? {
        val number = scope.token(index) as? Token.Number
        return number?.takeIf { !it.spaceBefore && secondsFormat.matches(it.digits) }?.value
    }

    private companion object {
        const val MAX_HOUR_DIGITS = 6
        val secondsFormat = Regex("""\d\d(\.\d{1,9})?""")
        val halves = listOf(DateTimeRule.beforeNoon to 0, DateTimeRule.afterNoon to 12)
    }
}

/** Two digits without a space before them. */
internal fun LiteralScope.tightDigitsAt(index: Int): Int? = numberAt(index, 2..2).takeIf { !token(index).spaceBefore }
