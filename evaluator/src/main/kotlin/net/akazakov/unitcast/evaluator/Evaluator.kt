package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.Pi
import java.math.BigDecimal
import java.math.BigInteger
import kotlin.math.abs

/**
 * Finds out what a tree is worth, with exact fractions. Money is converted with the [rates][ExchangeRates], days begin
 * where the user is. It decides nothing about how to show the result.
 */
public class Evaluator(rates: ExchangeRates, here: NamedZone) {
    private val conversion = Conversion(rates)
    private val quantities = Quantities(conversion)
    private val arithmetic = Arithmetic(conversion)
    private val functions = Functions(arithmetic, quantities)
    private val moments = Moments(here)

    public fun evaluate(tree: Node): Evaluation = try {
        Evaluation.Success(resultOf(tree))
    } catch (exception: EvaluationException) {
        Evaluation.Failure(exception.error)
    }

    private fun resultOf(tree: Node): Result {
        val target = (tree as? Convert)?.target
        return when (val value = valueOf(tree)) {
            is Measure -> amountOf(value, target, tree)
            is PointValue -> with(value) { PointInTime(at, zone, isDay, target) }
        }
    }

    private fun valueOf(node: Node): Value = locating(node) { calculate(node) }

    private fun calculate(node: Node): Value = when (node) {
        is NumberLiteral -> plain(literal(node.value))
        is ConstantValue -> plain(if (node.constant == Constant.Pi) Pi else EulersNumber)
        is Quantity -> quantities.quantity(numberOf(node.magnitude), node.unit)
        is Percent -> percent(numberOf(node.magnitude))
        is Negate -> arithmetic.negate(measureOf(node.operand))
        is Factorial -> plain(factorial(numberOf(node.operand)).toFraction())
        is Binary -> binary(node)
        is Call -> functions.call(node.function, node.arguments.map(::measureOf))
        is Convert -> convert(valueOf(node.value), node.target)
        is DateValue, is Moment, is Timestamp, is TimeOfDay -> momentOf(node)
    }

    private fun momentOf(node: Node): PointValue = when (node) {
        is DateValue -> moments.startOf(node.date)
        is Moment -> PointValue(node.dateTime.atZone(node.zone.id), node.zone, isDay = false)
        is Timestamp -> moments.ofEpoch(numberOf(node.seconds))
        else -> error("$node is not a moment. The parser gives every other time of day a date.")
    }

    private fun measureOf(node: Node): Measure = valueOf(node) as Measure

    private fun numberOf(node: Node): Fraction = measureOf(node).value

    private fun convert(value: Value, target: Target): Value = when (value) {
        is Measure -> quantities.convert(value, target)

        is PointValue if target is Target.Zone ->
            PointValue(value.at.withZoneSameInstant(target.zone.id), target.zone, isDay = false)

        is PointValue -> value
    }

    private fun binary(node: Binary): Value {
        val left = node.left
        val right = node.right
        if (left is TimeOfDay && right is TimeOfDay) return moments.difference(left.time, right.time)
        return when (val value = valueOf(left)) {
            is Measure -> combine(node.operator, value, measureOf(right))
            is PointValue -> move(value, node.operator, valueOf(right))
        }
    }

    private fun combine(operator: Operator, left: Measure, right: Measure): Measure = when (operator) {
        Operator.Add -> arithmetic.sum(left, right)
        Operator.Subtract -> arithmetic.difference(left, right)
        Operator.Multiply -> arithmetic.product(left, right)
        Operator.Divide -> arithmetic.quotient(left, right)
        Operator.Power -> arithmetic.power(left, right.value)
    }

    private fun move(point: PointValue, operator: Operator, other: Value): Value = when (other) {
        is PointValue -> moments.difference(point, other)

        is Measure -> {
            val time = other.span ?: CalendarSpan.ofSeconds(other.value)
            moments.shift(point, if (operator == Operator.Subtract) -time else time)
        }
    }
}

private fun amountOf(measure: Measure, target: Target?, tree: Node): Amount = locating(tree) {
    // The root of a length may be a step on the way, but as a result it means nothing.
    if (measure.dimension.exponents.values.any { it.denominator != BigInteger.ONE }) fail(Reason.OutOfDomain)
    with(measure) { Amount(value, dimension, source, target, tree.isWrittenAmount()) }
}

/** Errors point at the [node] whose operation failed. */
private fun <T> locating(node: Node, operation: () -> T): T = try {
    operation()
} catch (exception: CalculationException) {
    throw EvaluationException(EvaluationError(exception.reason, node.span), exception)
}

private fun literal(value: BigDecimal): Fraction {
    val digits = value.precision().toLong() + abs(value.scale().toLong())
    return if (digits > MAX_DIGITS) fail(Reason.TooLarge) else Fraction.of(value)
}
