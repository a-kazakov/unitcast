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
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.parser.core.tree.place
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.dimension
import java.math.BigDecimal
import java.math.BigInteger
import java.time.temporal.ChronoUnit
import kotlin.math.abs

/** The digits of the second calculation for a screen. */
private const val OTHER_DIGITS = 60

/**
 * Finds out what a tree is worth, with exact fractions. Money is converted with the [rates][ExchangeRates], days begin
 * where the user is. It decides nothing about how to show the result.
 *
 * Numbers that are not fractions have the digits that a screen needs, or about as many as `digits` says. Each step may
 * lose some of them, so only two evaluations with different numbers of digits show which ones are right.
 */
public class Evaluator private constructor(rates: ExchangeRates, here: NamedZone, digits: Int?, isSecond: Boolean) {
    public constructor(rates: ExchangeRates, here: NamedZone, digits: Int? = null) :
        this(rates, here, digits, isSecond = false)

    private val math: RealMath = if (digits == null) MachineMath else LongMath(digits)

    /** The sizes of units with the same value of pi. */
    public val conversion: Conversion = Conversion(rates, math.pi)
    private val quantities = Quantities(conversion)
    private val arithmetic = Arithmetic(conversion)

    /** What a part of the tree is worth, or `null` if it is not an amount. */
    private val amountAt: (Node) -> Measure? = { node ->
        try {
            context(math) { valueOf(node) as? Measure }
        } catch (_: EvaluationException) {
            null
        }
    }

    /** The same calculation without any rounding, for the trees that it is possible for. */
    public val exact: ExactEvaluator = ExactEvaluator(conversion, amountAt)

    /** The same query with other digits. Only a number without any rounding is the same in both. */
    private val second by lazy {
        if (isSecond) null else Evaluator(rates, here, digits?.let { it / 2 } ?: OTHER_DIGITS, isSecond = true)
    }
    private val functions =
        Functions(arithmetic, quantities, math, Jumps(quantities, exact, digits) { second?.amountAt?.invoke(it) })
    private val moments = Moments(here)

    public fun evaluate(tree: Node): Evaluation = try {
        context(math) { Evaluation.Success(resultOf(tree, valueOf(tree))) }
    } catch (exception: EvaluationException) {
        Evaluation.Failure(exception.error)
    }

    /** How this duration moves a date, or `null` if only its length matters. */
    internal fun spanOf(duration: Node): CalendarSpan? = try {
        context(math) { (valueOf(duration) as? Measure)?.span }
    } catch (_: EvaluationException) {
        null
    }

    context(_: RealMath)
    private fun valueOf(node: Node): Value = locating(node) { calculate(node) }

    context(_: RealMath)
    private fun calculate(node: Node): Value = when (node) {
        is NumberLiteral -> plain(literal(node.value))
        is ConstantValue -> plain(node.constant.value())
        is Quantity -> quantities.quantity(amountIn(node.magnitude).value, node.unit)
        is Percent -> percent(numberOf(node.magnitude))
        is Negate -> arithmetic.negate(amountIn(node.operand))
        is Factorial -> plain(factorial(numberOf(node.operand), node.step).toFraction())
        is Binary -> binary(node)
        is PerUnit -> arithmetic.product(amountIn(node.value), quantities.quantity(Scalar.One, node.unit))
        is Call -> functions.call(node, node.arguments.map { amountIn(it) })
        is Convert if node.isNumber -> numberIn(node)
        is Convert -> convert(valueOf(node.value), node.target)
        is DateValue, is Moment, is Timestamp, is TimeOfDay -> momentOf(node)
    }

    context(_: RealMath)
    private fun momentOf(node: Node): PointValue = when (node) {
        is DateValue -> moments.startOf(node.date)
        is Moment -> PointValue(node.dateTime.atZone(node.zone.id), node.zone, isDay = false)
        is Timestamp -> moments.ofEpoch(numberOf(node.seconds))
        else -> error("$node is not a moment. The parser gives every other time of day a date.")
    }

    context(_: RealMath)
    private fun amountIn(node: Node): Measure = valueOf(node) as Measure

    /** An ordinary number: nobody counts to infinity. */
    context(_: RealMath)
    private fun numberOf(node: Node): Fraction = amountIn(node).value.real()

    /** The number before the unit of the target. */
    context(_: RealMath)
    private fun numberIn(node: Convert): Measure {
        val amount = convert(valueOf(node.value), node.target) as Measure
        return plain(amount.value / quantities.factorOf(checkNotNull(amount.unit)))
    }

    context(_: RealMath)
    private fun convert(value: Value, target: Target): Value = when (value) {
        is Measure -> quantities.convert(value, target)

        is PointValue if target is Target.Day -> value.dayIn(target.zone ?: value.zone)

        is PointValue -> target.place?.let { zone ->
            PointValue(value.at.withZoneSameInstant(zone.id), zone, isDay = false)
        } ?: value
    }

    context(_: RealMath)
    private fun binary(node: Binary): Value {
        val left = node.left
        val right = node.right
        if (left is TimeOfDay && right is TimeOfDay) return moments.difference(left.time, right.time)
        return when (val value = valueOf(left)) {
            is Measure -> arithmetic.apply(node.operator, value, amountIn(right))
            is PointValue -> move(value, node.operator, valueOf(right))
        }
    }

    context(_: RealMath)
    private fun move(point: PointValue, operator: Operator, other: Value): Value = when (other) {
        is PointValue -> moments.difference(point, other)

        is Measure -> {
            val time = other.span ?: CalendarSpan.ofSeconds(other.value.real())
            moments.shift(point, if (operator == Operator.Subtract) -time else time)
        }
    }
}

context(_: RealMath)
private fun Arithmetic.apply(operator: Operator, left: Measure, right: Measure): Measure = when (operator) {
    Operator.Add -> sum(left, right)
    Operator.Subtract -> difference(left, right)
    Operator.Multiply -> product(left, right)
    Operator.Divide -> quotient(left, right)
    Operator.Power -> power(left, right.value)
}

context(_: RealMath)
private fun resultOf(tree: Node, value: Value): Result {
    val target = (tree as? Convert)?.target
    return when (value) {
        is Measure -> amountOf(value, target, tree)

        is PointValue -> with(value) {
            PointInTime(at.truncatedTo(ChronoUnit.SECONDS), zone, isDay, target, tree.writtenFormOf(this))
        }
    }
}

/** The form in which this tree writes the [point], or `null`. A time that the clocks skip isn't the one shown. */
private fun Node.writtenFormOf(point: PointValue): Target? = when (this) {
    is Timestamp -> Target.Timestamp.takeIf { seconds is NumberLiteral }
    is DateValue -> Target.Zone(point.zone)
    is Moment -> Target.Zone(zone).takeIf { point.at.toLocalDateTime() == dateTime }
    else -> null
}

context(_: RealMath)
private fun amountOf(measure: Measure, target: Target?, tree: Node): Amount = locating(tree) {
    // The root of a length may be a step on the way, but as a result it means nothing.
    if (measure.dimension.exponents.values.any { it.denominator != BigInteger.ONE }) fail(Reason.OutOfDomain)
    with(measure) {
        Amount(value.withoutNoise(), dimension, source, target, tree.isWrittenAmount(), tree.writtenParts())
    }
}

/** Errors point at the [node] whose operation failed. */
private fun <T> locating(node: Node, operation: () -> T): T = try {
    operation()
} catch (exception: CalculationException) {
    throw EvaluationException(EvaluationError(exception.reason, node.span), exception)
}

context(math: RealMath)
private fun Constant.value(): Scalar = when (this) {
    Constant.Pi -> math.pi.toScalar()
    Constant.Tau -> (math.pi * Fraction.of(2)).toScalar()
    Constant.E -> math.e.toScalar()
    Constant.Phi -> ((Fraction.One + root(Fraction.of(5), 2)) / Fraction.of(2)).toScalar()
    Constant.ImaginaryUnit -> Scalar.ImaginaryUnit
    Constant.Infinity -> Scalar.Infinite.Positive
}

private fun literal(value: BigDecimal): Fraction {
    val digits = value.precision().toLong() + abs(value.scale().toLong())
    return if (digits > MAX_DIGITS) fail(Reason.TooLarge) else Fraction.of(value)
}
