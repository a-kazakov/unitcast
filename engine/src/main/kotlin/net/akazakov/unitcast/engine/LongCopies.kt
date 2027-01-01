package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import java.math.BigDecimal
import java.math.RoundingMode

/** The length of the beginning of a long number in a menu. With the largest font, it still fits into one line. */
private const val SHOWN_LENGTH = 17
private const val ELLIPSIS = "…"

/** What people need of a number that is more precise than the screen. */
private const val PLACES = 10

/** Writes the [numbers] with more digits for other programs, which expect this [decimalSeparator]. */
internal class LongCopies(private val numbers: LongNumbers, private val decimalSeparator: Char) {
    /**
     * The number of the [answer] with [PLACES] digits after the point, and with many digits. There are none if it is
     * just the one that the screen [shows][shown].
     */
    fun of(answer: Answer, shown: BigDecimal): List<AnswerCopy> {
        val number = numbers.numberOf(answer)
        val digits = number?.digits()
        if (digits == null || digits.compareTo(shown) == 0) return emptyList()
        val sign = if (number.value.sign < 0) "-" else ""
        val ways = listOf(AnswerCopy.Way.Decimals to shortOf(digits, shown), AnswerCopy.Way.Precise to digits)
        return ways.mapNotNull { (way, number) ->
            number?.let {
                AnswerCopy(way, sign + write(it) { part -> part }, sign + write(it, ::startOf), it.precision())
            }
        }
    }

    /**
     * The [digits] up to the last of the [PLACES], or `null` if there are no others, or if the screen [shows][shown]
     * the same number, or more places of a tiny one.
     */
    private fun shortOf(digits: BigDecimal, shown: BigDecimal): BigDecimal? {
        if (digits.scale() <= PLACES || shown.stripTrailingZeros().scale() > PLACES) return null
        return digits.setScale(PLACES, RoundingMode.HALF_UP).stripTrailingZeros().takeIf { it.compareTo(shown) != 0 }
    }

    private fun startOf(number: String): String =
        if (number.length <= SHOWN_LENGTH) number else number.take(SHOWN_LENGTH).trimEnd(decimalSeparator) + ELLIPSIS

    /** The [digits] without groups, and a power of ten if they need one. The number before it goes through [part]. */
    private fun write(digits: BigDecimal, part: (String) -> String): String {
        val isUsual = digits < exponentFrom && digits >= exponentBelow
        val exponent = if (isUsual) 0 else digits.precision() - digits.scale() - 1
        val number = digits.movePointLeft(exponent).toPlainString().replace('.', decimalSeparator)
        return part(number) + if (isUsual) "" else "e$exponent"
    }
}
