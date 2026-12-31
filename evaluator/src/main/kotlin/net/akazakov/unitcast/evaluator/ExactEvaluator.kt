package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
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
import net.akazakov.unitcast.units.dimension
import kotlin.math.abs

/** A longer literal is not a number that a short exact form can have. */
private const val MAX_PLACES = 100

private val hundredth = ExactNumber.of(Fraction.of(1, 100))

/**
 * Calculates a tree without any rounding. Each step has an exact value or ends the calculation: nothing looks at a
 * decimal number to guess where it comes from. It is only for trees that [Evaluator] can calculate, and knows nothing
 * about their errors.
 */
public class ExactEvaluator(conversion: Conversion) {
    private val fractions = FractionFunctions(conversion)

    /** The exact number of this [unit], or without one of base units, that the [tree] is worth, or `null`. */
    public fun numberOf(tree: Node, unit: UnitExpression? = null): ExactNumber? {
        val value = valueOf(tree)?.number
        return if (unit == null) value else unit.exactSize()?.let { value?.div(it) }
    }

    private fun valueOf(node: Node): Exact? = when (node) {
        is NumberLiteral -> plain(node.fraction()?.let(ExactNumber::of))
        is ConstantValue -> plain(node.constant.exactValue())
        is Quantity -> inUnits(node.magnitude, node.unit)
        is PerUnit -> inUnits(node.value, node.unit)
        is Percent -> quantity(valueOf(node.magnitude)?.number?.times(hundredth))
        is Negate -> valueOf(node.operand)?.let { Exact(-it.number, it.isPlain) }
        is Factorial -> valueOf(node.operand)?.let { plain(fractions.factorial(it, node.step)) }
        is Binary -> binary(node)
        is Call -> call(node)
        is Convert -> converted(node)
        else -> null
    }

    private fun inUnits(magnitude: Node, unit: UnitExpression): Exact? =
        unit.exactSize()?.let { size -> quantity(valueOf(magnitude)?.number?.times(size)) }

    private fun binary(node: Binary): Exact? {
        val left = valueOf(node.left)
        val right = valueOf(node.right)
        if (left == null || right == null) return null
        val number = when (node.operator) {
            Operator.Add -> left.number + right.number
            Operator.Subtract -> left.number - right.number
            Operator.Multiply -> left.number * right.number
            Operator.Divide -> left.number / right.number
            Operator.Power -> right.number.fraction?.let { left.number.power(it) }
        }
        return number?.let { Exact(it, left.isPlain && right.isPlain) }
    }

    private fun call(node: Call): Exact? {
        val arguments = node.arguments.mapNotNull(::valueOf)
        if (arguments.size < node.arguments.size) return null
        val number = exactFunctions[node.function]?.invoke(arguments.map { it.number })
            ?: fractions.call(node, arguments)
        return when (node.function.signature) {
            Signature.ToAngle -> quantity(number)
            Signature.Angle -> plain(number)
            else -> number?.let { value -> Exact(value, arguments.all { it.isPlain }) }
        }
    }

    /** Angles are the only quantities that an answer shows in this form. */
    private fun converted(node: Convert): Exact? {
        val unit = (node.target as? Target.Unit)?.expression?.takeIf { it.dimension().isNone }
        val size = unit?.exactSize()
        val number = valueOf(node.value)?.number
        return when {
            size == null -> null
            node.isNumber -> plain(number?.div(size))
            else -> quantity(number)
        }
    }
}

/** A [number] of base units. It [is plain][isPlain] if no unit and no percent sign has a say in it. */
internal class Exact(val number: ExactNumber, val isPlain: Boolean)

private fun plain(number: ExactNumber?): Exact? = number?.let { Exact(it, isPlain = true) }

private fun quantity(number: ExactNumber?): Exact? = number?.let { Exact(it, isPlain = false) }

private fun NumberLiteral.fraction(): Fraction? =
    value.takeIf { it.precision() + abs(it.scale().toLong()) <= MAX_PLACES }?.let { Fraction.of(it) }

private fun Constant.exactValue(): ExactNumber? = when (this) {
    Constant.Pi -> ExactNumber.Pi

    Constant.Tau -> ExactNumber.Pi * ExactNumber.of(Fraction.of(2))

    Constant.Phi -> ExactNumber.of(Fraction.of(5, 4)).power(Fraction.of(1, 2))
        ?.plus(ExactNumber.of(Fraction.of(1, 2)))

    Constant.E, Constant.ImaginaryUnit, Constant.Infinity -> null
}
