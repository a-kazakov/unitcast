package net.akazakov.unitcast.parser.rules.datetime

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import java.math.BigDecimal
import java.time.LocalTime

/** The hour [written] in the text, and the [number] of it on the clock of the whole day. */
internal class WrittenHour(
    val written: Int,
    val number: Int = written,
    /** Whether the word next to it is of a clock that starts to count at another hour. */
    val isShifted: Boolean = false,
)

/** Digits with colons, or an hour with a word that makes it one, up to the token [end]. */
internal class ClockMatch(
    val end: Int,
    /** Where the digits end. */
    val digitsEnd: Int,
    private val hour: WrittenHour,
    private val minutes: Int,
    /** `null` if there are only two numbers. */
    private val seconds: BigDecimal?,
    /** `null` if the clock counts the whole day. */
    private val part: DayPart?,
    /** Whether the digits can also be a duration. */
    val isDuration: Boolean,
    /** Whether the word for the hour is also a unit, which is the more likely meaning. */
    val isLastResort: Boolean,
) {
    val isShifted: Boolean get() = hour.isShifted

    /** Whether only a clock of the whole day shows this hour. */
    val isOfWholeDay: Boolean get() = part == null && hour.written !in 1..HOURS / 2

    private val isWithinHour: Boolean get() = minutes < SIXTY && (seconds ?: BigDecimal.ZERO) < SIXTY.toBigDecimal()

    /** Without a fraction of the second; `null` if no clock shows this. */
    val time: LocalTime?
        get() {
            val number = hour.number
            val ofDay = part?.hourOf(number % (HOURS / 2)) ?: number
            // An hour of the whole day may agree with the word next to it.
            val isPossible = isWithinHour && number < HOURS && (ofDay == number || number in 1..HOURS / 2)
            return if (isPossible) LocalTime.of(ofDay, minutes, seconds?.toInt() ?: 0) else null
        }

    /** The number of the first part, with the others as sixtieths; `null` if they are sixty or more. */
    val sixtieths: Fraction?
        get() {
            val rest =
                Fraction.of(minutes, SIXTY) + Fraction.of(seconds ?: BigDecimal.ZERO) / Fraction.of(SIXTY * SIXTY)
            return if (isWithinHour) Fraction.of(hour.written) + rest else null
        }

    /**
     * The numbers of a duration, the first of which has the [largest] unit and each next one the part of the one before
     * it; `null` if there is no such duration. Two numbers begin with the second unit if the first one is more than a
     * day or if [isShort].
     */
    fun duration(largest: CatalogUnit, isShort: Boolean): List<Pair<BigDecimal, CatalogUnit>>? {
        val numbers = listOfNotNull(hour.written.toBigDecimal(), minutes.toBigDecimal(), seconds)
        val first = if (seconds == null && (isShort || hour.written >= HOURS)) largest.part else largest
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
        val part = scope.partAt(index)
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
        // The phrase for a zone may begin with the word for the hour.
        val mark = scope.roleAt(digits, DateTimeRule.oclock)
            ?.takeIf { scope.roleAt(digits, DateTimeRule.zoneBefore) == null }
        val part = partAfter(before, mark?.end ?: digits)
        return if (hours == null || minutes == null) {
            null
        } else {
            val hour = hourOf(index, hours, mark?.value ?: before.zero, part.value)
            val isUnit = mark != null && scope.unitNamesAt(digits).isNotEmpty()
            val isDuration = part.value == null && !before.hasMark && (mark == null || isUnit)
            ClockMatch(part.end, digits, hour, minutes, seconds, part.value, isDuration, isDuration && isUnit)
        }
    }

    /** An hour with the part of the day or a word next to it, which minutes may follow. */
    private fun readHour(before: Beginning): ClockMatch? {
        val hours = hoursAt(before.end) ?: return null
        val word = scope.roleAt(hours.end, DateTimeRule.oclock)
        // The phrase for the part of the day may begin with the word for the hour.
        val mark = word?.takeIf { scope.partAt(hours.end) == null }
        val minutes = minutesAfter(before, hours.end, mark?.end)
        val part = partAfter(before, minutes?.end ?: mark?.end ?: hours.end)
        val hasMark = mark != null || before.hasMark
        val units = scope.unitNamesAt(hours.end)
        val isUnit = if (hasMark && part.value == null) units.isNotEmpty() else units.any { it.end > part.end }
        val sixtieths = minutes?.value ?: hours.value.second
        val hour = hourOf(before.end, hours.value.first, word?.value ?: before.zero, part.value)
        return ClockMatch(part.end, hours.end, hour, sixtieths, seconds = null, part.value, isDuration = false, isUnit)
            .takeIf { hasMark || (part.value != null && !(sixtieths > 0 && isUnitAt(before, hours.end))) }
    }

    /** The minutes after the hour, which ends at the token [end], or at [marked] if a word for the hour follows. */
    private fun minutesAfter(before: Beginning, end: Int, marked: Int?): WordMatch<Int>? =
        (marked ?: end.takeIf { before.hasMark })?.let(::minutesAt)
            ?: scope.halfAt(end)?.takeIf { before.part != null || scope.partAt(it.end) != null }

    /** One phrase for an hour and a half. */
    private fun readHalfHour(before: Beginning): ClockMatch? {
        val phrase = scope.roleAt(before.end, DateTimeRule.halfHour) ?: return null
        val part = partAfter(before, phrase.end)
        val hour = checkNotNull(phrase.value).let { WrittenHour(it, it, isShifted = before.zero in 1..<HALF_DAY) }
        return ClockMatch(part.end, phrase.end, hour, SIXTY / 2, null, part.value, isDuration = false, false)
    }

    /** The part of the day from [before] the hour, or else the one at [end], where the time ends otherwise. */
    private fun partAfter(before: Beginning, end: Int): WordMatch<DayPart?> =
        (if (before.part == null) scope.partAt(end) else null) ?: WordMatch(end, before.part)

    /**
     * The hour with this [number], written at [index], on a clock that starts to count at [zero]: from 1 to 12 with a
     * word for the [part] of the day, or else an hour of the whole day. Only the clock of the whole day shows numbers
     * with a zero before them, zero and those above twelve.
     */
    private fun hourOf(index: Int, number: Int, zero: Int, part: DayPart?): WrittenHour {
        val isPadded = (scope.token(index) as? Token.Number)?.digits.orEmpty().let { it.length > 1 && it[0] == '0' }
        return when {
            zero == 0 || isPadded || number !in 1..HALF_DAY -> number
            part != null -> (number + zero - 1) % HALF_DAY + 1
            else -> (number % HALF_DAY + zero) % (2 * HALF_DAY)
        }.let { WrittenHour(number, it, isShifted = zero in 1..<HALF_DAY) }
    }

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

    /** The minutes after the word for the hour: a word for the half of it, or digits that a word may follow. */
    private fun minutesAt(index: Int): WordMatch<Int>? {
        val number = scope.numberAt(index, 1..2)?.takeIf { it < SIXTY }
        val mark = scope.roleAt(index + 1, DateTimeRule.pastHour)
        return scope.halfAt(index) ?: number?.takeIf { mark != null || scope.numberAt(index, 2..2) != null }
            ?.let { WordMatch(mark?.end ?: (index + 1), it) }
    }

    /** Whether what looks like a part of the day at [index] is rather a unit after an amount with a point. */
    private fun isUnitAt(before: Beginning, index: Int): Boolean =
        before.part == null && scope.unitNamesAt(index).isNotEmpty()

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
    }
}

/** Two digits without a space before them. */
internal fun LiteralScope.tightDigitsAt(index: Int): Int? = numberAt(index, 2..2).takeIf { !token(index).spaceBefore }

private val dayParts = listOf(
    DateTimeRule.beforeNoon to DayPart.BeforeNoon,
    DateTimeRule.afterNoon to DayPart.AfterNoon,
    DateTimeRule.night to DayPart.Night,
)

private fun LiteralScope.partAt(index: Int): WordMatch<DayPart>? = dayParts.firstNotNullOfOrNull { (role, part) ->
    roleAt(index, role)?.let { WordMatch(it.end, part) }
}

/** Thirty minutes, if the word at [index] says so. */
private fun LiteralScope.halfAt(index: Int): WordMatch<Int>? =
    roleAt(index, DateTimeRule.halfPast)?.let { WordMatch(it.end, HALF_HOUR) }

private const val HALF_HOUR = 30
