package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigDecimal

/** A smaller part of a number may be an error of the arithmetic, whose functions have 15 digits. */
private val noise = Fraction.of(BigDecimal("1e-12"))

/** The same for the arithmetic with more digits. */
private val longNoise = Fraction.of(BigDecimal("1e-80"))

/** Tells whether the answers to a query, whose meaning is this [tree], have more digits than the screen shows. */
internal class Rounding(tree: Node, private val numbers: LongNumbers) {
    private val isExact = !tree.mayLoseDigits()

    /**
     * Whether the [value] of an [answer] is not just the number that the screen [shows][shown], which has no sign. If
     * only the errors of the arithmetic could make the difference, or hide one, a calculation with more digits decides.
     * Few queries need it: those with a function or a power whose result looks like a short number.
     */
    fun hides(answer: Answer, value: Fraction, shown: Fraction): Boolean = when {
        isExact -> value.absolute() != shown
        differs(value, shown) -> true
        else -> numbers.quickNumberOf(answer)?.let { differs(it, shown, longNoise) } == true
    }

    /** The same for an answer that is [written] with one number, or for one of its numbers. */
    fun hides(answer: Answer, value: Fraction, written: WrittenNumber): Boolean =
        hides(answer, value, Fraction.of(written.value))

    /** Whether the screen [shows][shown] a different number from the [value], apart from an [error] of this part of it. */
    fun differs(value: Fraction, shown: Fraction, error: Fraction = noise): Boolean {
        val size = value.absolute()
        return (size - shown).absolute() > size * error
    }
}

/** Whether something in this tree may have a result that is not a fraction. */
private fun Node.mayLoseDigits(): Boolean = when (this) {
    is Call -> true
    is Binary if operator == Operator.Power -> true
    is ConstantValue -> constant != Constant.ImaginaryUnit && constant != Constant.Infinity
    else -> parts.any { it.mayLoseDigits() }
}
