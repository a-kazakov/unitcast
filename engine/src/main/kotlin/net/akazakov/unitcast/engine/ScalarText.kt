package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.Scalar
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute

private const val INFINITY = "∞"
private const val IMAGINARY_UNIT = "i"

/** Writes numbers that are not real, or infinite. A query can contain them in the same form. */
internal class ScalarText(private val numbers: NumberText) {
    /** Such as `11 − 2i`, `2i` or `−∞`. */
    fun text(value: Scalar): String = when (value) {
        Scalar.Infinite.Positive -> INFINITY

        Scalar.Infinite.Negative -> "$MINUS$INFINITY"

        is Scalar.Finite if value.isReal -> part(value.real)

        is Scalar.Finite if value.real.sign == 0 -> imaginary(value.imaginary)

        is Scalar.Finite -> {
            val sign = if (value.imaginary.sign < 0) MINUS else '+'
            "${part(value.real)} $sign ${imaginary(value.imaginary.absolute())}"
        }
    }

    /** The same with parentheses around a sum, so that the unit belongs to all of it. */
    fun textBeforeUnit(value: Scalar): String =
        text(value).let { if (value is Scalar.Finite && !value.isReal && value.real.sign != 0) "($it)" else it }

    private fun part(number: Fraction): String = numbers.format(number, Precision.Plain)

    private fun imaginary(number: Fraction): String = when (val text = part(number)) {
        "1" -> IMAGINARY_UNIT
        "${MINUS}1" -> "$MINUS$IMAGINARY_UNIT"
        else -> text + IMAGINARY_UNIT
    }
}
