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
    /** `null` if the clock counts the whole day. */
    private val part: DayPart?,
    /** Whether there is a word for the hour, so that the digits cannot be a duration. */
    private val hasMark: Boolean,
    /** Whether that word is also a unit, which is the more likely meaning. */
    val isLastResort: Boolean,
) {
    /** Whether the digits can also be a duration. */
    val isDuration: Boolean get() = part == null && !hasMark

    private val isWithinHour: Boolean get() = minutes < SIXTY && (seconds ?: BigDecimal.ZERO) < SIXTY.toBigDecimal()

    /** Without a fraction of the second; `null` if no clock shows this. */
    val time: LocalTime?
        get() {
            val isPossible = isWithinHour && if (part == null) hours < HOURS else hours in 1..HOURS / 2
            val hour = part?.hourOf(hours % (HOURS / 2)) ?: hours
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

/** What a word next to an hour says about it. */
internal enum class DayPart(private val firstEvening: Int) {
    BeforeNoon(firstEvening = 12),
    AfterNoon(firstEvening = 0),

    /** From the evening until the early morning. */
    Night(firstEvening = 6),
    ;

    /** The hour of the whole day for the [hour] from 0 to 11. */
    fun hourOf(hour: Int): Int = if (hour < firstEvening) hour else hour + 12
}

/** Reads times of day. */
internal class ClockReader(private val scope: LiteralScope) {
    /** What stands before the number of the hour, up to the token [end]. */
    private class Beginning(
        val end: Int,
        val part: DayPart?,
        /** Whether there is a word that makes the number an hour. */
        val hasMark: Boolean,
        /** The hour at which the clock starts to count. */
        val zero: Int,
    )

    fun read(index: Int): ClockMatch? {
        val part = partAt(index)
        val word = scope.roleAt(part?.end ?: index, DateTimeRule.oclockBefore)
        val before = Beginning(word?.end ?: part?.end ?: index, part?.value, word != null, word?.value ?: 0)
        val clock = if (scope.isTight(before.end + 1, ":")) readColons(before) else null
        return clock ?: readHour(before) ?: readHalfHour(before)
    }

    private fun readColons(before: Beginning): ClockMatch? {
        val index = before.end
        val minutes = scope.tightDigitsAt(index + 2)
        val hours = scope.numberAt(index, 1..MAX_HOUR_DIGITS)
        val seconds = if (scope.isTight(index + 3, ":")) secondsAt(index + 4) else null
        val digits = index + if (seconds == null) 3 else 5
        val mark = scope.roleAt(digits, DateTimeRule.oclock)?.takeIf { scope.unitNamesAt(digits).isEmpty() }
        val part = partAfter(before, mark?.end ?: digits)
        return if (hours == null || minutes == null) {
            null
        } else {
            val hour = hours.from(mark?.value ?: before.zero)
            ClockMatch(part.end, hour, minutes, seconds, part.value, before.hasMark || mark != null, false)
        }
    }

    /** An hour with the part of the day or a word next to it, which minutes may follow. */
    private fun readHour(before: Beginning): ClockMatch? {
        val hours = hoursAt(before.end) ?: return null
        val word = scope.roleAt(hours.end, DateTimeRule.oclock)
        // The phrase for the part of the day may begin with the word for the hour.
        val mark = word?.takeIf { partAt(hours.end) == null }
        val minutes = (mark?.end ?: hours.end.takeIf { before.hasMark })?.let(::minutesAt)
        val part = partAfter(before, minutes?.end ?: mark?.end ?: hours.end)
        val hasMark = mark != null || before.hasMark
        val isUnit = hasMark && part.value == null && scope.unitNamesAt(hours.end).isNotEmpty()
        val hour = hours.value.first.from(word?.value ?: before.zero)
        val sixtieths = minutes?.value ?: hours.value.second
        return ClockMatch(part.end, hour, sixtieths, seconds = null, part.value, hasMark, isUnit)
            .takeIf { hasMark || (part.value != null && sixtieths == 0) }
    }

    /** One phrase for an hour and a half. */
    private fun readHalfHour(before: Beginning): ClockMatch? {
        val phrase = scope.roleAt(before.end, DateTimeRule.halfHour) ?: return null
        val part = partAfter(before, phrase.end)
        return ClockMatch(part.end, checkNotNull(phrase.value), SIXTY / 2, null, part.value, hasMark = true, false)
    }

    /** The part of the day from [before] the hour, or else the one at [end], where the time ends otherwise. */
    private fun partAfter(before: Beginning, end: Int): WordMatch<DayPart?> =
        (if (before.part == null) partAt(end) else null) ?: WordMatch(end, before.part)

    /** The usual number of the hour with this number on a clock that starts to count at [zero]. */
    private fun Int.from(zero: Int): Int =
        if (this in 1..HALF_DAY) (this + zero - 1) % HALF_DAY + 1 + (zero - zero % HALF_DAY) else this

    /** Digits, two of which may follow a point, or one word for a number, and the minutes that they say. */
    private fun hoursAt(index: Int): WordMatch<Pair<Int, Int>>? {
        val number = scope.token(index) as? Token.Number
        val word = scope.numberWordAt(index)?.takeIf { it.value.kind == NumberWordKind.Unit }
        return when {
            word != null -> {
                val (hours, rest) = word.value.value.divideAndRemainder(BigDecimal.ONE)
                WordMatch(word.end, hours.toInt() to (rest * SIXTY.toBigDecimal()).toInt())
            }

            number != null && hourFormat.matches(number.digits) -> {
                val parts = number.digits.split('.').map { it.toInt() }
                WordMatch(index + 1, parts.first() to (parts.getOrNull(1) ?: 0))
            }

            else -> null
        }
    }

    private fun partAt(index: Int): WordMatch<DayPart>? = parts.firstNotNullOfOrNull { (role, part) ->
        scope.roleAt(index, role)?.let { WordMatch(it.end, part) }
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
        const val HALF_DAY = 12
        val secondsFormat = Regex("""\d\d(\.\d{1,9})?""")
        val hourFormat = Regex("""\d{1,2}(\.\d\d)?""")
        val parts = listOf(
            DateTimeRule.beforeNoon to DayPart.BeforeNoon,
            DateTimeRule.afterNoon to DayPart.AfterNoon,
            DateTimeRule.night to DayPart.Night,
        )
    }
}

/** Two digits without a space before them. */
internal fun LiteralScope.tightDigitsAt(index: Int): Int? = numberAt(index, 2..2).takeIf { !token(index).spaceBefore }
