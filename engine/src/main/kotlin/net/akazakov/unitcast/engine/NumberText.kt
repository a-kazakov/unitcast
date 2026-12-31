package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.toDecimal
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode

/** What a number counts, which decides how many digits help the reader. */
internal enum class Precision(
    /** Digits of a number that is too small for two places after the point, or too long to be written out. */
    val digits: Int,
    val exponentDigits: Int,
) {
    /** No unit: people compare such numbers with other calculators. */
    Plain(digits = 10, exponentDigits = 10),
    Quantity(digits = 3, exponentDigits = 6),

    /** Two places after the point, also if they are zeros. */
    Money(digits = 3, exponentDigits = 6),

    /** A currency with a unit so large that people deal in small parts of it, like a bitcoin or an ounce of gold. */
    PreciousMoney(digits = 6, exponentDigits = 6),
}

/** More digits than anybody sees, to round from. */
private const val WORKING_DIGITS = 40

/** A quantity with no more digits than this is not rounded. */
private const val SHORT_DIGITS = 6
private const val DIGITS_AFTER_POINT = 12
internal const val MINUS = '\u2212'

private val twoPlacesFrom = BigDecimal("0.1")
internal val exponentFrom = BigDecimal("1e21")
internal val exponentBelow = BigDecimal("1e-7")

/**
 * A number as [text], the same without groups and with an ordinary minus as [plain] text, and the [value] of its digits
 * without the sign, which decides about the form of its unit.
 */
internal class WrittenNumber(
    val text: String,
    val plain: String,
    val value: BigDecimal,
    /** Whether the number has more digits than these. */
    val isRounded: Boolean = false,
) {
    val place: UnitPlace get() = UnitPlace.After(value)
}

/** Writes numbers as people do in one [locale]. */
internal class NumberText(private val locale: LocaleData) {
    /** A [value] with enough places after the point to show one [step]. Money has its own places. */
    fun format(value: Fraction, precision: Precision, step: Fraction? = null): String =
        write(value, precision, step).text

    /** Like [format], with the number that the reader sees. */
    fun write(value: Fraction, precision: Precision, step: Fraction? = null): WrittenNumber {
        if (value.sign == 0) return WrittenNumber("0", "0", BigDecimal.ZERO)
        val number = value.absolute().toDecimal(WORKING_DIGITS)
        val written = when {
            number >= exponentFrom || number < exponentBelow -> withExponent(number, precision.exponentDigits)

            value.denominator == BigInteger.ONE && precision == Precision.Plain -> written(number)

            else -> {
                val rounded = rounded(number, precision)
                val places = step?.takeIf { precision == Precision.Quantity }?.let(::placesOf) ?: 0
                val isEnough = rounded.scale() >= places
                written(if (isEnough) rounded else number.setScale(places, RoundingMode.HALF_UP).stripTrailingZeros())
            }
        }
        val sign = signOf(value)
        val isRounded = written.value.compareTo(number) != 0
        return WrittenNumber(
            sign + written.text,
            sign.withPlainMinus() + written.plain,
            written.value,
            isRounded,
        )
    }

    /** The digits in base [radix], cut after some places if they do not end. */
    fun digits(value: Fraction, radix: Int): String {
        val size = value.absolute()
        val whole = size.numerator / size.denominator
        val base = Fraction.of(radix)
        var rest = size - Fraction.of(whole, BigInteger.ONE)
        val places = StringBuilder()
        // A small number needs more places, or nothing would be left of it.
        while (rest.sign != 0 && (places.length < DIGITS_AFTER_POINT || isStillZero(whole, places))) {
            rest *= base
            val digit = rest.numerator / rest.denominator
            places.append(digit.toString(radix))
            rest -= Fraction.of(digit, BigInteger.ONE)
        }
        val point = if (places.isEmpty()) "" else locale.decimalSeparator.toString()
        return signOf(value) + whole.toString(radix) + point + places
    }

    private fun isStillZero(whole: BigInteger, places: CharSequence): Boolean =
        whole.signum() == 0 && places.all { it == '0' }

    /** A number that is an identifier rather than an amount, without groups. */
    fun ungrouped(value: Fraction): String {
        val number = value.absolute().toDecimal(WORKING_DIGITS).stripTrailingZeros()
        return signOf(value) + number.toPlainString().replace('.', locale.decimalSeparator)
    }

    private fun signOf(value: Fraction): String = if (value < Fraction.Zero) "$MINUS" else ""

    /** The place of the first digit that is not zero. */
    private fun placesOf(step: Fraction): Int = with(step.toDecimal(WORKING_DIGITS)) { scale() - precision() + 1 }

    private fun rounded(number: BigDecimal, precision: Precision): BigDecimal {
        val exact = number.stripTrailingZeros()
        val cents = number.setScale(2, RoundingMode.HALF_UP)
        return when (precision) {
            Precision.Money if number >= twoPlacesFrom -> cents
            Precision.Quantity if exact.precision() <= SHORT_DIGITS -> exact
            Precision.Quantity if number >= twoPlacesFrom -> cents.stripTrailingZeros()
            else -> number.round(MathContext(precision.digits)).stripTrailingZeros()
        }
    }

    private fun withExponent(number: BigDecimal, digits: Int): WrittenNumber {
        val rounded = number.round(MathContext(digits)).stripTrailingZeros()
        val exponent = rounded.precision() - rounded.scale() - 1
        return written(rounded.movePointLeft(exponent), "e$exponent", rounded)
    }

    /** The [digits] and what [follows] them, which together are the [value]. */
    private fun written(digits: BigDecimal, follows: String = "", value: BigDecimal = digits): WrittenNumber {
        val parts = digits.toPlainString().split(".")
        val whole = parts[0]
        val groups = locale.groupSeparator?.let { separator ->
            whole.reversed().chunked(3).joinToString(separator.toString()).reversed()
        }
        val end = (parts.getOrNull(1)?.let { locale.decimalSeparator + it } ?: "") + follows
        return WrittenNumber((groups ?: whole) + end, whole + end, value)
    }
}
