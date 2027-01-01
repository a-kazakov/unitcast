package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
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
import net.akazakov.unitcast.units.CalendarUnits
import net.akazakov.unitcast.units.Length
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitLengths
import java.math.BigDecimal
import java.math.BigInteger

/**
 * The same tree for the parsed line, with the length of every month, year, decade and century: `1 year` becomes
 * `365 days`, `3 months` `3 × 30 days`, and `/month` `/30 days`. In the unit of an answer the length is given beside
 * the
 * name. Months that are added to a date follow the calendar and do not change.
 */
public fun Evaluator.withLengths(tree: Node): Node = StatedLengths(this).statedIn(tree)

/** The units of the durations that move a date. They follow the calendar and have no length. */
public fun Node.unitsOnCalendar(): List<UnitFactor> = if (this is Binary && movesPoint) {
    left.unitsOnCalendar() + right.factors()
} else {
    parts.flatMap { it.unitsOnCalendar() }
}

private fun Node.factors(): List<UnitFactor> =
    (this as? Quantity)?.unit?.factors.orEmpty() + parts.flatMap { it.factors() }

private class StatedLengths(private val evaluator: Evaluator) {
    fun statedIn(node: Node): Node = when (node) {
        is Quantity -> statedIn(node)
        is PerUnit -> node.copy(value = statedIn(node.value), unit = node.unit.withLengths())
        is Convert -> node.copy(value = statedIn(node.value), target = node.target.withLengths())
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
        val right = if (node.movesPoint) onCalendar(node.right) else statedIn(node.right)
        val divisor = (right as? Quantity)?.takeIf { node.operator == Operator.Divide }
        val length = divisor?.asLength()
        return when {
            length == null -> node.copy(left = left, right = right)
            divisor.unit.factors.size == 1 -> left.per(divisor.unit.factors.single().copy(unit = length, exponent = -1))
            else -> node.copy(left = left, right = divisor.withFactor())
        }
    }

    /** A duration that moves a date. Of its months, only the remainder after the whole ones needs a length. */
    private fun onCalendar(duration: Node): Node {
        val time = evaluator.spanOf(duration)
        return when {
            time == null -> statedIn(duration)
            time.months.denominator == BigInteger.ONE -> duration
            else -> time.toNode(duration.span)
        }
    }

    /** The number and the units with a fixed length, times the length of each other unit. */
    private fun statedIn(node: Quantity): Node {
        val magnitude = statedIn(node.magnitude)
        val (above, below) = node.unit.factors.partition { it.exponent > 0 }
        val (open, others) = above.partition { it.unit.length != null }
        val divisors = UnitExpression(below).withLengths()
        if (open.isEmpty()) return node.copy(magnitude = magnitude, unit = UnitExpression(others + divisors.factors))
        val amount = when {
            others.isNotEmpty() -> Quantity(magnitude, UnitExpression(others), node.span)
            magnitude.foldedOrNull(MAX_DIGITS) == Fraction.One -> null
            else -> magnitude
        }
        val product = (listOfNotNull(amount) + open.map(::powerOf)).reduce { product, factor ->
            Binary(Operator.Multiply, product, factor, node.span)
        }
        return if (below.isEmpty()) product else PerUnit(product, divisors, node.span)
    }

    /** One of the unit of a [factor], or its power. */
    private fun powerOf(factor: UnitFactor): Node {
        val unit = UnitExpression(listOf(factor.copy(exponent = 1))).withLengths()
        val one = Quantity(oneAt(factor.span), unit, factor.span)
        val exponent = NumberLiteral(factor.exponent.toBigDecimal(), written = null, factor.span)
        return if (factor.exponent == 1) one else Binary(Operator.Power, one, exponent, factor.span)
    }
}

/** The unit that a reader of the line takes `365 days` for after a division sign, whatever follows it. */
private fun Quantity.asLength(): CatalogUnit? {
    val factor = unit.factors.first().takeIf { it.exponent == 1 }
    val days = magnitude.foldedOrNull(MAX_DIGITS)
    return when {
        factor == null || days == null -> null
        factor.unit == CalendarUnits.day -> UnitLengths.find(days)?.alone
        else -> factor.unit.takeIf { it.statedLength?.isWholeName == true }
    }
}

/** The same with a product as the number, which is not a name of a unit. */
private fun Quantity.withFactor(): Quantity =
    copy(magnitude = Binary(Operator.Multiply, oneAt(magnitude.span), magnitude, magnitude.span))

private fun oneAt(place: Span) = NumberLiteral(BigDecimal.ONE, written = null, place)

private fun Node.per(divisor: UnitFactor): Node {
    val whole = span.union(divisor.span)
    return when {
        // The name of one year, `365 days`, has a number already.
        this is Quantity && unit.factors.none { it.exponent > 0 && it.unit.statedLength != null } ->
            Quantity(magnitude, UnitExpression(unit.factors + divisor), whole)

        this is PerUnit -> PerUnit(value, UnitExpression(unit.factors + divisor), whole)

        isNumber -> Quantity(this, UnitExpression(listOf(divisor)), whole)

        else -> PerUnit(this, UnitExpression(listOf(divisor)), whole)
    }
}

private fun Target.withLengths(): Target = when (this) {
    is Target.Unit -> Target.Unit(expression.withLengths { it.besideName })
    is Target.Units -> Target.Units(expressions.map { unit -> unit.withLengths { it.besideName } })
    is Target.Zone, is Target.Day, is Target.NumberBase, is Target.Written, Target.Percent, Target.Timestamp -> this
}

/** Every unit without a fixed length has it in its name. What is [above] the line may also keep its usual name. */
private fun UnitExpression.withLengths(above: (Length) -> CatalogUnit = { it.alone }) = UnitExpression(
    factors.map { factor ->
        val name = if (factor.exponent > 0) above else { length -> length.alone }
        factor.copy(unit = factor.unit.length?.let(name) ?: factor.unit)
    },
)

private val CatalogUnit.length: Length? get() = UnitData.definitionOf(this).length

/** Whether this moves a moment by a duration. */
private val Binary.movesPoint: Boolean get() = left.isPoint && !right.isPoint

/** Whether this is a moment and not an amount. */
private val Node.isPoint: Boolean
    get() = when (this) {
        is DateValue, is Moment, is TimeOfDay, is Timestamp -> true
        is Convert -> value.isPoint
        is Binary -> movesPoint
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
