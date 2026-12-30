package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigInteger
import kotlin.math.acos
import kotlin.math.acosh
import kotlin.math.asin
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tanh

/** Roots of a higher degree are not exact. */
private const val MAX_DEGREE = 100

/** Of an angle whose function was not called by a query. */
private val usualAngle = UnitFactor(UnitData.catalog.angles.all.first(), exponent = 1, Span(0, 0))

/** The functions of the grammar. The parser has checked the number and the dimensions of the arguments. */
internal class Functions(private val arithmetic: Arithmetic, private val quantities: Quantities) {
    private val functions: Map<MathFunction, (List<Measure>) -> Measure> =
        mapOf(
            MathFunction.SquareRoot to { arithmetic.rootOf(it.first(), 2) },
            MathFunction.CubeRoot to { arithmetic.rootOf(it.first(), 3) },
            MathFunction.AnyRoot to { (value, degree) -> anyRoot(value, degree.value) },
            MathFunction.Power to { (base, exponent) -> arithmetic.power(base, exponent.value) },
            MathFunction.Factorial to { plain(factorial(it.first().value).toFraction()) },
            MathFunction.Absolute to { inUnit(it.first(), Fraction::absolute) },
            MathFunction.Sign to { plain(Fraction.of(it.first().value.sign)) },
            MathFunction.Truncate to { inUnit(it.first()) { value -> truncate(value).toFraction() } },
            MathFunction.Floor to { inUnit(it.first()) { value -> floor(value).toFraction() } },
            MathFunction.Ceiling to { inUnit(it.first()) { value -> -floor(-value).toFraction() } },
            MathFunction.Round to { inUnit(it.first()) { value -> roundHalfAway(value).toFraction() } },
            MathFunction.Average to { it.first().withValue(mean(it)) },
            MathFunction.Median to { it.first().withValue(median(it)) },
            MathFunction.Sum to { it.reduce(arithmetic::sum) },
            MathFunction.Minimum to { it.first().withValue(sorted(it).first()) },
            MathFunction.Maximum to { it.first().withValue(sorted(it).last()) },
            MathFunction.StandardDeviation to ::standardDeviation,
            MathFunction.Variance to ::squaredDeviation,
            MathFunction.Hypotenuse to ::hypotenuse,
            MathFunction.Modulo to { (value, divisor) -> rest(value, divisor) },
            MathFunction.NaturalLogarithm to { logarithm(it.first(), plain(EulersNumber)) },
            MathFunction.Logarithm to { (value, base) -> logarithm(value, base) },
            MathFunction.Exponential to { plain(power(EulersNumber, it.first().value)) },
            MathFunction.Sine to { real(withinOneTurn(it.first()), ::sin) },
            MathFunction.Cosine to { real(withinOneTurn(it.first()), ::cos) },
            MathFunction.Tangent to { real(withinOneTurn(it.first())) { angle -> sin(angle).over(cos(angle)) } },
            MathFunction.Cotangent to { real(withinOneTurn(it.first())) { angle -> cos(angle).over(sin(angle)) } },
            MathFunction.Secant to { real(withinOneTurn(it.first())) { angle -> 1.0.over(cos(angle)) } },
            MathFunction.Cosecant to { real(withinOneTurn(it.first())) { angle -> 1.0.over(sin(angle)) } },
            MathFunction.ArcSine to { angle(ratio(it.first()), ::asin) },
            MathFunction.ArcCosine to { angle(ratio(it.first()), ::acos) },
            MathFunction.ArcTangent to { angle(it.first(), ::atan) },
            // Between 0 and pi, like the angle whose cosine and sine have this ratio.
            MathFunction.ArcCotangent to { angle(it.first()) { value -> atan2(1.0, value) } },
            MathFunction.ArcSecant to { angle(ratio(reciprocal(it.first())), ::acos) },
            MathFunction.ArcCosecant to { angle(ratio(reciprocal(it.first())), ::asin) },
            MathFunction.HyperbolicSine to { hyperbolic(it.first(), ::sinh) },
            MathFunction.HyperbolicCosine to { hyperbolic(it.first(), ::cosh) },
            MathFunction.HyperbolicTangent to { hyperbolic(it.first(), ::tanh) },
            MathFunction.HyperbolicCotangent to { reciprocal(hyperbolic(it.first(), ::tanh)) },
            MathFunction.InverseHyperbolicSine to { hyperbolic(it.first(), ::asinh) },
            MathFunction.InverseHyperbolicCosine to { hyperbolic(it.first(), ::acosh) },
            MathFunction.InverseHyperbolicTangent to { inverseTangent(it.first()) },
            MathFunction.InverseHyperbolicCotangent to { inverseTangent(reciprocal(it.first())) },
            MathFunction.GreatestCommonDivisor to { whole(it) { left, right -> left.gcd(right) } },
            MathFunction.LeastCommonMultiple to { whole(it, ::leastCommonMultiple) },
            MathFunction.Combinations to { (all, some) -> plain(combinations(all.value, some.value).toFraction()) },
            MathFunction.Permutations to { (all, some) -> plain(permutations(all.value, some.value).toFraction()) },
        )

    /** The value of a [call]. An angle has the unit that the call asks for. */
    fun call(call: Call, arguments: List<Measure>): Measure {
        val first = arguments.first()
        val comparable = arguments.map { if (it === first) it else it.turnedLike(first) }
        val result = functions.getValue(call.function)(comparable)
        return if (call.function.signature == Signature.ToAngle) {
            Measure(result.value, result.dimension, Target.Unit(UnitExpression(listOf(call.angle ?: usualAngle))))
        } else {
            result
        }
    }

    /** The same amount in the unit of [first] if one of them counts turns and the other angles. */
    private fun Measure.turnedLike(first: Measure): Measure {
        val turned = arithmetic.turned(this, first)
        return if (turned == value) this else Measure(turned, dimension, first.source)
    }

    /** Applies [function] to the number that stands before the unit, so that 5 ft 7 in rounds to whole feet. */
    private fun inUnit(argument: Measure, function: (Fraction) -> Fraction): Measure {
        val unit = argument.unit
        val size = when {
            unit != null -> quantities.factorOf(unit)
            argument.source == Target.Percent -> Fraction.of(1, 100)
            else -> Fraction.One
        }
        val number = (argument.value - argument.zero) / size
        return argument.withValue(function(number) * size + argument.zero)
    }

    /** The sample standard deviation. It is a difference, so on a scale it counts from the zero of the scale. */
    private fun standardDeviation(arguments: List<Measure>): Measure {
        val first = arguments.first()
        return first.withValue(root(variance(arguments), 2) + first.zero)
    }

    private fun squaredDeviation(arguments: List<Measure>): Measure {
        val first = arguments.first()
        val two = Fraction.of(2)
        val source = first.unit?.raisedTo(two)?.let { Target.Unit(it) }
        return Measure(variance(arguments), first.dimension.power(two), source)
    }

    private fun hypotenuse(sides: List<Measure>): Measure =
        arithmetic.rootOf(sides.map { arithmetic.power(it, Fraction.of(2)) }.reduce(arithmetic::sum), 2)

    private fun anyRoot(value: Measure, degree: Fraction): Measure {
        val isExact = degree.denominator == BigInteger.ONE && degree.sign > 0 && degree <= Fraction.of(MAX_DEGREE)
        return when {
            isExact -> arithmetic.rootOf(value, degree.numerator.toInt())
            degree.sign == 0 -> fail(Reason.OutOfDomain)
            else -> arithmetic.power(value, Fraction.One / degree)
        }
    }

    /** What is left of the [value]; it has the sign of the [divisor]. */
    private fun rest(value: Measure, divisor: Measure): Measure {
        val times = floor(arithmetic.quotient(value, divisor).value).toFraction()
        return arithmetic.difference(value, arithmetic.product(divisor, plain(times)))
    }
}

/** The same kind of amount with another value. The calendar does not know how long it is. */
private fun Measure.withValue(value: Fraction): Measure = Measure(value, dimension, source, zero)

private fun mean(arguments: List<Measure>): Fraction =
    arguments.map { it.value }.reduce(Fraction::plus) / Fraction.of(arguments.size)

/** The sample variance in base units. */
private fun variance(arguments: List<Measure>): Fraction {
    if (arguments.size < 2) fail(Reason.OutOfDomain)
    val mean = mean(arguments)
    val squares = arguments.map { (it.value - mean) * (it.value - mean) }.reduce(Fraction::plus)
    return squares / Fraction.of(arguments.size - 1)
}

private fun sorted(arguments: List<Measure>): List<Fraction> =
    arguments.map { it.value }.sortedWith { left, right -> left.compareTo(right) }

private fun median(arguments: List<Measure>): Fraction {
    val values = sorted(arguments)
    return (values[(values.size - 1) / 2] + values[values.size / 2]) / Fraction.of(2)
}

private fun whole(arguments: List<Measure>, function: (BigInteger, BigInteger) -> BigInteger): Measure =
    plain(arguments.map { wholeNumber(it.value) }.reduce(function).toFraction())
