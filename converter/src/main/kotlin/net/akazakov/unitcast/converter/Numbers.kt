package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension
import java.math.BigInteger

/** The numbers of one [amount] of [size] base units, as its own unit [source] counts them, in other units. */
internal class Numbers(
    private val conversion: Conversion,
    private val amount: Amount,
    private val size: Fraction,
    private val source: Form?,
) {
    /** The answer in this [form], or `null` if there is no rate or if it is one divided by zero. */
    fun answerIn(form: Form): Answer? = if (form.isSet) {
        combinedAnswer(size * conversion.turnFactor(source?.unit, form.unit), form.several, conversion)
    } else {
        numberIn(form.unit)?.let { Answer.Quantity(it, form.unit) }
    }

    /** The number that people read first in this [form]. */
    fun firstIn(form: Form): Fraction? = when (val answer = answerIn(form)) {
        is Answer.Combined -> answer.parts.first().number
        is Answer.Quantity -> answer.amount
        else -> null
    }

    /** This [answer] as the main one, with one of the smallest part that the user has written. */
    fun asMain(answer: Answer): Answer {
        val part = amount.parts.lastOrNull()?.let { conversion.factorOf(UnitData.expression(it.unit.id)) }
        val whole = (answer as? Answer.Quantity)?.unit?.takeIf { it.dimension() == amount.dimension }
            ?.let(conversion::factorOf)
        return if (part == null || whole == null) answer else Answer.Quantity(answer.amount, answer.unit, part / whole)
    }

    /** Whether both are the same unit, whatever their names are. */
    fun areSame(one: Form, other: Form): Boolean = one.key == other.key || ratioOf(one, other) == Fraction.One

    /** Whether the numbers in both only differ by the place of the decimal point. */
    fun areShifted(one: Form, other: Form): Boolean {
        val ratio = ratioOf(one, other)
        return ratio != null && isPowerOfTen(ratio.numerator) && isPowerOfTen(ratio.denominator)
    }

    /** How many of the [other] unit are always one of this [one], or `null` if that is not so simple. */
    private fun ratioOf(one: Form, other: Form): Fraction? {
        val isFixed = !one.isSet && !other.isSet && one.dimension == other.dimension && one.hasFixedRatioTo(other)
        val from = if (isFixed) conversion.factorOf(one.unit) else null
        return from?.let { size -> conversion.factorOf(other.unit)?.let { size / it } }
    }

    private fun numberIn(unit: UnitExpression): Fraction? {
        val factor = conversion.factorOf(unit)
        val value = size * conversion.turnFactor(source?.unit, unit)
        return when {
            factor == null -> null
            unit.dimension() == amount.dimension -> (value - conversion.zeroOf(unit)) / factor
            value.sign == 0 -> null
            else -> Fraction.One / value / factor
        }
    }

    private fun isPowerOfTen(number: BigInteger) = number == BigInteger.TEN.pow(number.toString().length - 1)
}
