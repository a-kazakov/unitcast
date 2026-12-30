package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.Pi
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigInteger
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.sin
import kotlin.math.tan

/** A cosine below this is zero, and the tangent has no value there. */
private const val ZERO_COSINE = 1e-15

/** The functions of the grammar. The parser has checked the number and the dimensions of the arguments. */
internal class Functions(private val arithmetic: Arithmetic, private val quantities: Quantities) {
    private val functions: Map<MathFunction, (List<Measure>) -> Measure> =
        mapOf(
            MathFunction.SquareRoot to { arithmetic.rootOf(it.first(), 2) },
            MathFunction.CubeRoot to { arithmetic.rootOf(it.first(), 3) },
            MathFunction.Absolute to { inUnit(it.first(), Fraction::absolute) },
            MathFunction.Floor to { inUnit(it.first()) { value -> floor(value).toFraction() } },
            MathFunction.Ceiling to { inUnit(it.first()) { value -> -floor(-value).toFraction() } },
            MathFunction.Round to { inUnit(it.first()) { value -> roundHalfAway(value).toFraction() } },
            MathFunction.Average to { it.first().withValue(mean(it)) },
            MathFunction.Median to { it.first().withValue(median(it)) },
            MathFunction.Sum to { it.reduce(arithmetic::sum) },
            MathFunction.Minimum to { it.first().withValue(sorted(it).first()) },
            MathFunction.Maximum to { it.first().withValue(sorted(it).last()) },
            MathFunction.StandardDeviation to ::standardDeviation,
            MathFunction.NaturalLogarithm to { logarithm(it.first()) { value -> naturalLogarithm(value) } },
            MathFunction.DecimalLogarithm to { logarithm(it.first(), ::decimalLogarithm) },
            MathFunction.BinaryLogarithm to { logarithm(it.first()) { value -> naturalLogarithm(value) / ln(2.0) } },
            MathFunction.Exponential to { plain(power(EulersNumber, it.first().value)) },
            MathFunction.Sine to { real(withinOneTurn(it.first()), ::sin) },
            MathFunction.Cosine to { real(withinOneTurn(it.first()), ::cos) },
            MathFunction.Tangent to { real(withinOneTurn(it.first()), ::tangent) },
            MathFunction.ArcSine to { real(ratio(it.first()), ::asin) },
            MathFunction.ArcCosine to { real(ratio(it.first()), ::acos) },
            MathFunction.ArcTangent to { real(it.first(), ::atan) },
            MathFunction.GreatestCommonDivisor to { whole(it) { left, right -> left.gcd(right) } },
            MathFunction.LeastCommonMultiple to { whole(it, ::leastCommonMultiple) },
            MathFunction.Combinations to { (all, some) -> plain(combinations(all.value, some.value).toFraction()) },
            MathFunction.Permutations to { (all, some) -> plain(permutations(all.value, some.value).toFraction()) },
        )

    fun call(function: MathFunction, arguments: List<Measure>): Measure {
        val first = arguments.first()
        val comparable = arguments.map { if (it === first) it else it.turnedLike(first) }
        return functions.getValue(function)(comparable)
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
        if (arguments.size < 2) fail(Reason.OutOfDomain)
        val mean = mean(arguments)
        val squares = arguments.map { (it.value - mean) * (it.value - mean) }.reduce(Fraction::plus)
        val first = arguments.first()
        return first.withValue(root(squares / Fraction.of(arguments.size - 1), 2) + first.zero)
    }
}

/** The same kind of amount with another value. The calendar does not know how long it is. */
private fun Measure.withValue(value: Fraction): Measure = Measure(value, dimension, source, zero)

private fun mean(arguments: List<Measure>): Fraction =
    arguments.map { it.value }.reduce(Fraction::plus) / Fraction.of(arguments.size)

private fun sorted(arguments: List<Measure>): List<Fraction> =
    arguments.map { it.value }.sortedWith { left, right -> left.compareTo(right) }

private fun median(arguments: List<Measure>): Fraction {
    val values = sorted(arguments)
    return (values[(values.size - 1) / 2] + values[values.size / 2]) / Fraction.of(2)
}

private fun real(argument: Measure, function: (Double) -> Double): Measure =
    plain(fromDoubleNearZero(function(argument.value.toDouble())))

/** The same angle without whole turns, which is exact here, but not in the arithmetic of the machine. */
private fun withinOneTurn(angle: Measure): Measure {
    val turn = Pi * Fraction.of(2)
    return plain(angle.value - floor(angle.value / turn).toFraction() * turn)
}

private fun tangent(angle: Double): Double = if (abs(cos(angle)) < ZERO_COSINE) fail(Reason.OutOfDomain) else tan(angle)

/** The argument of an inverse function, which is between -1 and 1. */
private fun ratio(argument: Measure): Measure =
    if (argument.value.absolute() > Fraction.One) fail(Reason.OutOfDomain) else argument

private fun logarithm(argument: Measure, function: (Fraction) -> Double): Measure =
    if (argument.value.sign <= 0) fail(Reason.OutOfDomain) else plain(fromDoubleNearZero(function(argument.value)))

/** The logarithm of the machine is exact for powers of ten. It only knows numbers in its range. */
private fun decimalLogarithm(value: Fraction): Double {
    val double = value.toDouble()
    return if (double.isFinite() && double > 0) log10(double) else naturalLogarithm(value) / ln(10.0)
}

private fun whole(arguments: List<Measure>, function: (BigInteger, BigInteger) -> BigInteger): Measure =
    plain(arguments.map { wholeNumber(it.value) }.reduce(function).toFraction())
