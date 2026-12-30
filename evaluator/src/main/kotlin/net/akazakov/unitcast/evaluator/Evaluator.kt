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
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.Pi
import net.akazakov.unitcast.units.dimension
import java.math.BigDecimal
import java.math.BigInteger
import java.time.temporal.ChronoUnit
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
        Evaluation.Success(resultOf(tree, valueOf(tree)))
    } catch (exception: EvaluationException) {
        Evaluation.Failure(exception.error)
    }

    /** How this duration moves a date, or `null` if only its length matters. */
    internal fun spanOf(duration: Node): CalendarSpan? = try {
        (valueOf(duration) as? Measure)?.span
    } catch (_: EvaluationException) {
        null
    }

    private fun valueOf(node: Node): Value = locating(node) { calculate(node) }

    private fun calculate(node: Node): Value = when (node) {
        is NumberLiteral -> plain(literal(node.value))
        is ConstantValue -> plain(if (node.constant == Constant.Pi) Pi else EulersNumber)
        is Quantity -> quantities.quantity(numberOf(node.magnitude), node.unit)
        is Percent -> percent(numberOf(node.magnitude))
        is Negate -> arithmetic.negate(amountIn(node.operand))
        is Factorial -> plain(factorial(numberOf(node.operand)).toFraction())
        is Binary -> binary(node)
        is PerUnit -> arithmetic.product(amountIn(node.value), quantities.quantity(Fraction.One, node.unit))
        is Call -> functions.call(node.function, node.arguments.map(::amountIn))
        is Convert -> convert(valueOf(node.value), node.target)
        is DateValue, is Moment, is Timestamp, is TimeOfDay -> momentOf(node)
    }

    private fun momentOf(node: Node): PointValue = when (node) {
        is DateValue -> moments.startOf(node.date)
        is Moment -> PointValue(node.dateTime.atZone(node.zone.id), node.zone, isDay = false)
        is Timestamp -> moments.ofEpoch(numberOf(node.seconds))
        else -> error("$node is not a moment. The parser gives every other time of day a date.")
    }

    /** In a formula, the angle that a function returns is a number: `asin(0.5) * 180 / pi` is 30, and not radians. */
    private fun operandOf(node: Node): Value {
        val value = valueOf(node)
        return if (value is Measure && node.isAngleOfFunction) plain(value.value) else value
    }

    private fun amountIn(node: Node): Measure = operandOf(node) as Measure

    private fun numberOf(node: Node): Fraction = (valueOf(node) as Measure).value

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
        return when (val value = operandOf(left)) {
            is Measure -> arithmetic.apply(node.operator, value, amountIn(right))
            is PointValue -> move(value, node.operator, valueOf(right))
        }
    }

    private fun move(point: PointValue, operator: Operator, other: Value): Value = when (other) {
        is PointValue -> moments.difference(point, other)

        is Measure -> {
            val time = other.span ?: CalendarSpan.ofSeconds(other.value)
            moments.shift(point, if (operator == Operator.Subtract) -time else time)
        }
    }
}

private fun Arithmetic.apply(operator: Operator, left: Measure, right: Measure): Measure = when (operator) {
    Operator.Add -> sum(left, right)
    Operator.Subtract -> difference(left, right)
    Operator.Multiply -> product(left, right)
    Operator.Divide -> quotient(left, right)
    Operator.Power -> power(left, right.value)
}

private fun resultOf(tree: Node, value: Value): Result {
    val target = (tree as? Convert)?.target
    return when (value) {
        is Measure -> amountOf(value, target, tree)
        is PointValue -> with(value) { PointInTime(at.truncatedTo(ChronoUnit.SECONDS), zone, isDay, target) }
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

private val Node.isAngleOfFunction: Boolean
    get() {
        val magnitude = (this as? Quantity)?.takeIf { it.unit.dimension().isNone }?.magnitude
        val call = (if (magnitude is Negate) magnitude.operand else magnitude) as? Call
        return call?.function?.signature == Signature.ToAngle
    }

private fun literal(value: BigDecimal): Fraction {
    val digits = value.precision().toLong() + abs(value.scale().toLong())
    return if (digits > MAX_DIGITS) fail(Reason.TooLarge) else Fraction.of(value)
}
