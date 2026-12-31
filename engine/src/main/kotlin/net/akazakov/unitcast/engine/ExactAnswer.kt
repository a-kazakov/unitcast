package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.evaluator.ExactEvaluator
import net.akazakov.unitcast.evaluator.ExactNumber
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.Turning
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.dimension
import net.akazakov.unitcast.units.turning
import java.math.BigDecimal
import java.math.BigInteger

/** An answer without rounding: a short [number] such as `√3/2`, and the name of its [unit] if it is an angle. */
public class ExactAnswer internal constructor(public val number: String, public val unit: String) {
    public val text: String = amountText(number, unit)

    override fun toString(): String = text
}

/** The exact forms of the answers to a query, whose meaning is this [tree]. */
internal class ExactAnswers(private val tree: Node, conversion: Conversion) {
    private val exact = ExactEvaluator(conversion)

    /**
     * The exact number of an [answer] that is a pure number or an angle, if that helps: the query calculates it, the
     * [shown] digits are rounded, and its form is short and says more than the query itself.
     */
    fun of(answer: Answer, shown: BigDecimal): ExactForm? {
        val unit = (answer as? Answer.Quantity)?.unit
        val canHaveForm = if (unit == null) answer is Answer.Number else unit.isAngle
        val number = if (canHaveForm && tree.isCalculation) exact.numberOf(tree, unit) else null
        val isShown = number?.fraction?.absolute() == Fraction.of(shown)
        return if (number == null || isShown) null else formOf(number, unit)
    }

    private fun formOf(number: ExactNumber, unit: UnitExpression?): ExactForm? =
        ExactForm.of(number)?.takeIf { it.symbols != writtenSymbols(unit) }

    /** The symbols of a query that is written like an exact form already, such as `sqrt(3)/2`, or `null`. */
    private fun writtenSymbols(unit: UnitExpression?): List<String>? = tree.symbols(unit)?.let(ExactForm::inOrder)
}

private val UnitExpression.isAngle: Boolean get() = dimension().isNone && turning() == Turning.Angle

/** Whether there is anything to calculate, besides the number of another unit. */
private val Node.isCalculation: Boolean
    get() = this is Binary || this is Call || this is Factorial || parts.any { it.isCalculation }

private fun Node.symbols(unit: UnitExpression?): List<String>? = when (this) {
    is NumberLiteral -> Fraction.of(value).takeIf { it.denominator == BigInteger.ONE }?.let { listOf("$it") }
    is ConstantValue -> if (constant == Constant.Pi) listOf(PI) else null
    is Quantity -> if (this.unit.isSameAs(unit)) magnitude.symbols(unit) else null
    is Convert, is Negate -> parts.single().symbols(unit)
    is Binary -> if (operator == Operator.Power) powerOf(left, right, unit) else symbolsOf(parts, unit)
    is Call -> rootOf(function)?.let { sign -> symbolsOf(parts, unit)?.plus(sign) }
    else -> null
}

/** A small whole power, such as the square of pi, is the same as a product. */
private fun powerOf(base: Node, exponent: Node, unit: UnitExpression?): List<String>? {
    val literal = (exponent as? NumberLiteral)?.value
    val count = (1..LARGEST_POWER).find { literal?.compareTo(it.toBigDecimal()) == 0 } ?: return null
    return symbolsOf(List(count) { base }, unit)
}

private fun symbolsOf(parts: List<Node>, unit: UnitExpression?): List<String>? =
    parts.map { it.symbols(unit) ?: return null }.flatten()

private fun rootOf(function: MathFunction): String? = when (function) {
    MathFunction.SquareRoot -> rootSigns[2]
    MathFunction.CubeRoot -> rootSigns[3]
    else -> null
}

private fun UnitExpression.isSameAs(other: UnitExpression?): Boolean =
    factors.map { it.unit to it.exponent } == other?.factors?.map { it.unit to it.exponent }
