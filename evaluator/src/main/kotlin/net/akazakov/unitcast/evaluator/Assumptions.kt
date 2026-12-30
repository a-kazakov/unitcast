package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.parser.core.tree.foldedOrNull
import net.akazakov.unitcast.units.Average
import net.akazakov.unitcast.units.CalendarUnits
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.pow
import java.math.BigDecimal
import java.math.BigInteger

/**
 * The same tree for the parsed line, with the average length of every month, year, decade and century that the value
 * relies on: `3 months` becomes `91.310625 days`. After a slash and in the unit of an answer the unit stays, but its
 * name states the length. Months that are added to a date follow the calendar and do not change.
 */
public fun Evaluator.withAverages(tree: Node): Node = AverageLengths(this).statedIn(tree)

private class AverageLengths(private val evaluator: Evaluator) {
    fun statedIn(node: Node): Node = when (node) {
        is Quantity -> inDays(node)
        is PerUnit -> node.copy(value = statedIn(node.value), unit = node.unit.named { it.divisor })
        is Convert -> node.copy(value = statedIn(node.value), target = node.target.withLength())
        is Binary -> statedIn(node)
        is Percent -> node.copy(magnitude = statedIn(node.magnitude))
        is Negate -> node.copy(operand = statedIn(node.operand))
        is Factorial -> node.copy(operand = statedIn(node.operand))
        is Call -> node.copy(arguments = node.arguments.map(::statedIn))
        is Timestamp -> node.copy(seconds = statedIn(node.seconds))
        is NumberLiteral, is ConstantValue, is DateValue, is TimeOfDay, is Moment -> node
    }

    private fun statedIn(node: Binary): Node {
        val left = statedIn(node.left)
        val right = if (node.left.isPoint && !node.right.isPoint) onCalendar(node.right) else statedIn(node.right)
        val divisor = (right as? Quantity)?.takeIf { node.operator == Operator.Divide }
        val average = divisor?.asAverage()
        return when {
            average == null -> node.copy(left = left, right = right)
            divisor.unit.factors.size == 1 -> left.per(UnitFactor(average.divisor, exponent = -1, divisor.span))
            else -> node.copy(left = left, right = divisor.withFactor())
        }
    }

    /** A duration that moves a date. Of its months, only what is left after the whole ones is an average. */
    private fun onCalendar(duration: Node): Node {
        val time = evaluator.spanOf(duration)
        return when {
            time == null || time.months.sign == 0 -> statedIn(duration)
            time.months.denominator == BigInteger.ONE -> duration
            else -> time.toNode(duration.span)
        }
    }

    /** Multiplied units become days, and the number grows with them. */
    private fun inDays(node: Quantity): Quantity {
        val size = node.unit.factors.filter { it.exponent > 0 }.fold(Fraction.One) { product, factor ->
            val length = averageOf(factor.unit)?.days
            if (length == null) product else product * Fraction.of(length).pow(factor.exponent)
        }
        val factors = node.unit.factors.map { factor ->
            val average = averageOf(factor.unit)
            when {
                average == null -> factor
                factor.exponent > 0 -> factor.copy(unit = CalendarUnits.day)
                else -> factor.copy(unit = average.divisor)
            }
        }
        return node.copy(magnitude = statedIn(node.magnitude).times(size), unit = UnitExpression(factors))
    }
}

/** The unit that a reader of the line takes `365.2425 days` for after a sign of division, whatever follows it. */
private fun Quantity.asAverage(): Average? {
    val factor = unit.factors.first().takeIf { it.unit == CalendarUnits.day && it.exponent == 1 }
    val days = (magnitude as? NumberLiteral)?.value
    return if (factor == null || days == null) null else UnitData.averageOf(days)
}

/** The same with a product as the number, which is no name of a unit. */
private fun Quantity.withFactor(): Quantity {
    val one = NumberLiteral(BigDecimal.ONE, written = null, magnitude.span)
    return copy(magnitude = Binary(Operator.Multiply, one, magnitude, magnitude.span))
}

private fun Node.per(divisor: UnitFactor): Node {
    val whole = span.union(divisor.span)
    return when {
        this is Quantity -> Quantity(magnitude, UnitExpression(unit.factors + divisor), whole)
        this is PerUnit -> PerUnit(value, UnitExpression(unit.factors + divisor), whole)
        isNumber -> Quantity(this, UnitExpression(listOf(divisor)), whole)
        else -> PerUnit(this, UnitExpression(listOf(divisor)), whole)
    }
}

private fun Target.withLength(): Target = when (this) {
    is Target.Unit -> Target.Unit(expression.named { it.target })
    is Target.Units -> Target.Units(expressions.map { unit -> unit.named { it.target } })
    is Target.Zone, is Target.NumberBase, Target.Percent, Target.Timestamp -> this
}

private fun UnitExpression.named(name: (Average) -> CatalogUnit) =
    UnitExpression(factors.map { it.copy(unit = averageOf(it.unit)?.let(name) ?: it.unit) })

private fun averageOf(unit: CatalogUnit): Average? = UnitData.definitionOf(unit).average

/** The product as one number if it has an exact decimal form, so that the line is short. */
private fun Node.times(factor: Fraction): Node {
    if (factor == Fraction.One) return this
    val product = foldedOrNull(MAX_DIGITS)?.let { exactDecimal(it * factor) }
    return if (product != null) {
        NumberLiteral(product, written = null, span)
    } else {
        Binary(Operator.Multiply, this, NumberLiteral(checkNotNull(exactDecimal(factor)), written = null, span), span)
    }
}

internal fun exactDecimal(value: Fraction): BigDecimal? = try {
    value.numerator.toBigDecimal().divide(value.denominator.toBigDecimal())
} catch (_: ArithmeticException) {
    null
}

/** Whether this is a moment and not an amount. */
private val Node.isPoint: Boolean
    get() = when (this) {
        is DateValue, is Moment, is TimeOfDay, is Timestamp -> true
        is Convert -> value.isPoint
        is Binary -> left.isPoint && !right.isPoint
        else -> false
    }

private val Node.isNumber: Boolean
    get() = when (this) {
        is NumberLiteral, is ConstantValue, is Percent, is Factorial -> true
        is Negate -> operand.isNumber
        is Binary -> left.isNumber && right.isNumber
        is Call -> arguments.all { it.isNumber }
        else -> false
    }
