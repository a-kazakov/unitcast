package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.toDecimal
import java.math.BigDecimal

/** The length of the beginning of a long number in a menu. With the largest font, it still fits into one line. */
private const val SHOWN_LENGTH = 17
private const val ELLIPSIS = "…"

/** The digits of the longest number that is copied in full. */
private const val MOST_DIGITS = 10_000

/** That many zeros at the end of a long number are not an accident. */
private const val END_ZEROS = 20

/** Writes the [numbers] with many digits for other programs, which expect this [decimalSeparator]. */
internal class LongCopies(private val numbers: LongNumbers, private val decimalSeparator: Char) {
    /** The number of the [answer] with many digits, unless it is just the one that the screen [shows][shown]. */
    fun of(answer: Answer, shown: BigDecimal): AnswerCopy? {
        val number = numbers.numberOf(answer) ?: return null
        val digits = digitsOf(number)
        val sign = if (number.value.sign < 0) "-" else ""
        val copy = AnswerCopy(
            AnswerCopy.Way.Precise,
            sign + write(digits) { it },
            sign + write(digits, ::startOf),
            digits.precision(),
        )
        return copy.takeIf { digits.compareTo(shown) != 0 }
    }

    /**
     * All digits of a terminating decimal, up to [MOST_DIGITS]. Of any other one [LONG_DIGITS], even if the last ones
     * are
     * zeros.
     */
    private fun digitsOf(number: LongNumber): BigDecimal {
        val size = number.value.absolute()
        val whole = if (number.isExact) size.toDecimalOrNull()?.stripTrailingZeros() else null
        val exact = whole?.takeIf { it.precision() <= MOST_DIGITS }
        val digits = (exact ?: size.toDecimal(LONG_DIGITS)).stripTrailingZeros()
        val missing = LONG_DIGITS - digits.precision()
        // Many zeros in a row are not digits, but the end of the number.
        return if (exact != null || missing >= END_ZEROS) digits else digits.setScale(digits.scale() + missing)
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
