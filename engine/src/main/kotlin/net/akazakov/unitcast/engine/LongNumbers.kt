package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.converter.numberFor
import net.akazakov.unitcast.evaluator.Evaluation
import net.akazakov.unitcast.evaluator.Evaluator
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.toDecimal
import java.math.BigDecimal

/** The digits of a number that never ends. */
internal const val LONG_DIGITS = 100

/** The digits of the two calculations. Whatever is smaller than the last of them counts as zero. */
private const val FEWER_DIGITS = 640
private const val MORE_DIGITS = 1280

/** Enough to tell a number from an error of the arithmetic, and fast enough for every letter that the user types. */
private const val QUICK_DIGITS = 120

/** The digits of the longest number that is written out in full. */
private const val MOST_DIGITS = 10_000

/** That many zeros at the end of a long number are not an accident. */
private const val END_ZEROS = 20

/** A [value] of which the first [LONG_DIGITS] digits are right, or all of them if it [is exact][isExact]. */
internal class LongNumber(val value: Fraction, val isExact: Boolean) {
    /**
     * All digits of a terminating decimal, up to [MOST_DIGITS]. Of any other one [LONG_DIGITS], even if the last ones
     * are
     * zeros. There is no sign.
     */
    fun digits(): BigDecimal {
        val size = value.absolute()
        val whole = if (isExact) size.toDecimalOrNull()?.stripTrailingZeros() else null
        val exact = whole?.takeIf { it.precision() <= MOST_DIGITS }
        val digits = (exact ?: size.toDecimal(LONG_DIGITS)).stripTrailingZeros()
        val missing = LONG_DIGITS - digits.precision()
        // Many zeros in a row are not digits, but the end of the number.
        return if (exact != null || missing >= END_ZEROS) digits else digits.setScale(digits.scale() + missing)
    }
}

/**
 * The numbers of the answers to a query, whose meaning is this [tree], with [LONG_DIGITS] digits.
 *
 * Any step of a calculation can lose digits, for example the difference of two numbers that are nearly the same. So the
 * query is calculated twice, with far more digits than those of the answer, and only what both results have in common
 * is right. It takes some milliseconds, so it must not run where somebody waits for the interface. Nothing is
 * calculated before the first question.
 */
internal class LongNumbers(private val tree: Node, private val rates: ExchangeRates, private val here: NamedZone) {
    private class Calculated(val result: Result, val conversion: Conversion)

    private val quick by lazy { calculate(QUICK_DIGITS) }
    private val first by lazy { calculate(FEWER_DIGITS) }
    private val second by lazy { calculate(MORE_DIGITS) }

    private fun calculate(digits: Int): Calculated? {
        val evaluator = Evaluator(rates, here, digits)
        return (evaluator.evaluate(tree) as? Evaluation.Success)?.let { Calculated(it.result, evaluator.conversion) }
    }

    /**
     * The number of an [answer] to the query, or `null` if it is not a single number. It has more digits than that of
     * the
     * answer, but nobody has checked them.
     */
    fun quickNumberOf(answer: Answer): Fraction? = quick?.let { answer.numberFor(it.result, it.conversion) }

    /**
     * The number of an [answer] to the query, or `null` if it is not a single number, or if not all digits are sure.
     */
    fun numberOf(answer: Answer): LongNumber? {
        val less = first?.let { answer.numberFor(it.result, it.conversion) }
        val more = second?.let { answer.numberFor(it.result, it.conversion) }
        return when {
            less == null || more == null -> null
            less == more -> LongNumber(more, isExact = true)
            more.sign == 0 || !haveSameDigits(less, more) -> null
            else -> LongNumber(more, isExact = false)
        }
    }

    private fun haveSameDigits(first: Fraction, second: Fraction): Boolean =
        first.toDecimal(LONG_DIGITS).compareTo(second.toDecimal(LONG_DIGITS)) == 0
}
