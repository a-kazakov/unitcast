package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.Turning
import net.akazakov.unitcast.units.turning
import java.util.IdentityHashMap
import kotlin.math.abs

/** A longer literal is no number that a short exact form can have. */
private const val MAX_PLACES = 100

private val hundredth = ExactNumber.of(Fraction.of(1, 100))

/**
 * Calculates a tree without any rounding. Each step has an exact value or ends the calculation: nothing looks at a
 * decimal number to guess where it comes from. It is only for trees that [Evaluator] can calculate, and knows nothing
 * about their errors. Which unit, zero and dimension a step has is not decided again: that is what the evaluator
 * [makes of it][measureOf].
 */
public class ExactEvaluator internal constructor(conversion: Conversion, private val measureOf: (Node) -> Measure?) {
    private val fractions = FractionFunctions(conversion)
    private val units = ExactUnits(conversion)

    /** Every step asks for its own one, and the evaluator begins each time at the leaves. */
    private val measures = IdentityHashMap<Node, Measure>()

    /** The exact number of this [unit], or without one of base units, that the [tree] is worth, or `null`. */
    public fun numberOf(tree: Node, unit: UnitExpression? = null): ExactNumber? {
        val value = valueOf(tree)
        return if (unit == null) value?.amount else value?.let { units.stepIn(it, unit) }?.dividedBy(units.sizeOf(unit))
    }

    private fun valueOf(node: Node): Exact? = when (node) {
        is NumberLiteral -> plain(node.fraction()?.let(ExactNumber::of))
        is ConstantValue -> plain(node.constant.exactValue())
        is Quantity -> inUnits(node, node.magnitude, node.unit)
        is PerUnit -> inUnits(node, node.value, node.unit)
        is Percent -> quantity(node, valueOf(node.magnitude)?.number?.times(hundredth))
        is Negate -> valueOf(node.operand)?.let { result(node, -it.number, it.isPlain) }
        is Factorial -> valueOf(node.operand)?.let { plain(fractions.factorial(it, node.step)) }
        is Binary -> binary(node)
        is Call -> call(node)
        is Convert -> converted(node)
        else -> null
    }

    private fun inUnits(node: Node, magnitude: Node, unit: UnitExpression): Exact? =
        units.sizeOf(unit)?.let { size -> quantity(node, valueOf(magnitude)?.number?.times(size)) }

    private fun binary(node: Binary): Exact? {
        val left = valueOf(node.left)
        val right = valueOf(node.right)
        if (left == null || right == null) return null
        val step = units.turned(right.number, right.unit, left.unit)
        val number = when (node.operator) {
            Operator.Add -> step?.let { left.number + it }
            Operator.Subtract -> step?.let { left.number - it }
            Operator.Multiply -> left.number * right.number
            Operator.Divide -> left.number / right.number
            Operator.Power -> right.number.fraction?.let { left.number.power(it) }
        }
        return result(node, number, left.isPlain && right.isPlain)
    }

    private fun call(node: Call): Exact? {
        val arguments = node.arguments.mapNotNull(::valueOf)
        if (arguments.size < node.arguments.size || arguments.any { it.isScaled }) return null
        val number = exactFunctions[node.function]?.invoke(arguments.map { it.number })
            ?: fractions.call(node, arguments)
        return when (node.function.signature) {
            Signature.ToAngle -> quantity(node, number)
            Signature.Angle -> plain(number)
            else -> result(node, number, arguments.all { it.isPlain })
        }
    }

    private fun converted(node: Convert): Exact? {
        val value = valueOf(node.value)
        val unit = when (val target = node.target) {
            is Target.Unit -> target.expression
            is Target.Units -> target.expressions.first()
            else -> null
        }
        if (value == null || unit == null) return quantity(node, value?.amount)
        val step = units.stepIn(value, unit)
        return if (node.isNumber) {
            plain(step?.plus(units.zeroOf(unit))?.dividedBy(units.sizeOf(unit)))
        } else {
            quantity(node, step)
        }
    }

    private fun result(node: Node, number: ExactNumber?, isPlain: Boolean): Exact? =
        if (isPlain) plain(number) else quantity(node, number)

    /** The value of this [node] is that many base units from the zero of its unit. */
    private fun quantity(node: Node, number: ExactNumber?): Exact? {
        val measure = if (number == null) null else measures[node] ?: measureOf(node)?.also { measures[node] = it }
        return measure?.let { Exact(checkNotNull(number), it.unit, it.dimension, it.zero, isPlain = false) }
    }
}

/**
 * A [number] of base units, counted from the [zero] of its [unit]. It [is plain][isPlain] if no unit and no percent
 * sign has a say in it.
 */
internal class Exact(
    val number: ExactNumber,
    val unit: UnitExpression?,
    val dimension: Dimension,
    val zero: Fraction,
    val isPlain: Boolean,
) {
    /** The same counted from zero itself. */
    val amount: ExactNumber? get() = number + ExactNumber.of(zero)

    /** Whether the number of base units alone is not enough for a function: degrees of a thermometer, and turns. */
    val isScaled: Boolean get() = zero.sign != 0 || unit?.turning() == Turning.Cycle
}

private fun plain(number: ExactNumber?): Exact? =
    number?.let { Exact(it, unit = null, Dimension.None, Fraction.Zero, isPlain = true) }

private fun NumberLiteral.fraction(): Fraction? =
    value.takeIf { it.precision() + abs(it.scale().toLong()) <= MAX_PLACES }?.let { Fraction.of(it) }

private fun Constant.exactValue(): ExactNumber? = when (this) {
    Constant.Pi -> ExactNumber.Pi

    Constant.Tau -> ExactNumber.Pi * ExactNumber.of(Fraction.of(2))

    Constant.Phi -> ExactNumber.of(Fraction.of(5, 4)).power(Fraction.of(1, 2))
        ?.plus(ExactNumber.of(Fraction.of(1, 2)))

    Constant.E -> ExactNumber.E

    Constant.ImaginaryUnit, Constant.Infinity -> null
}
