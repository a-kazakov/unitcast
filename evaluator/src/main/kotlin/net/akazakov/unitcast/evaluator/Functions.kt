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

/** Roots of a higher degree are not exact. */
internal const val MAX_DEGREE = 100

/** Of an angle whose function was not called by a query. */
private val usualAngle = UnitFactor(UnitData.angles.all.first(), exponent = 1, Span(0, 0))

/** The functions of the grammar. The parser has checked the number and the dimensions of the arguments. */
internal class Functions(
    private val arithmetic: Arithmetic,
    private val quantities: Quantities,
    private val math: RealMath,
    /** Not needed if the results of the [math] have no errors. */
    private val jumps: Jumps? = null,
) {
    private val functions: Map<MathFunction, (List<Measure>) -> Measure> = context(math) {
        mapOf(
            MathFunction.SquareRoot to { arithmetic.rootOf(it.first(), 2) },
            MathFunction.CubeRoot to { arithmetic.rootOf(it.first(), 3) },
            MathFunction.AnyRoot to { (value, degree) -> anyRoot(value, degree.value.real()) },
            MathFunction.Power to { (base, exponent) -> arithmetic.power(base, exponent.value) },
            MathFunction.Factorial to { plain(factorial(it.first().value.real()).toFraction()) },
            MathFunction.Absolute to { inUnit(it.first()) { value -> value.size() } },
            MathFunction.Re to { inUnit(it.first()) { value -> value.parts().real.toScalar() } },
            MathFunction.Im to { inUnit(it.first()) { value -> value.parts().imaginary.toScalar() } },
            MathFunction.Conjugate to { inUnit(it.first()) { value -> value.parts().conjugate() } },
            MathFunction.Argument to { plain(it.first().value.parts().direction()) },
            MathFunction.Sign to { plain(Fraction.of(it.first().value.sign())) },
            MathFunction.Truncate to { rounded(it.first(), ::truncate) },
            MathFunction.Floor to { rounded(it.first(), ::floor) },
            MathFunction.Ceiling to { rounded(it.first()) { value -> -floor(-value) } },
            MathFunction.Round to { rounded(it.first(), ::roundHalfAway) },
            MathFunction.Average to { it.first().withValue(mean(it)) },
            MathFunction.Median to { it.first().withValue(median(it)) },
            MathFunction.Sum to { it.reduce { sum, next -> arithmetic.sum(sum, next) } },
            MathFunction.Minimum to { it.first().withValue(sorted(it).first()) },
            MathFunction.Maximum to { it.first().withValue(sorted(it).last()) },
            MathFunction.StandardDeviation to { standardDeviation(it) },
            MathFunction.Variance to { squaredDeviation(it) },
            MathFunction.Hypotenuse to { hypotenuse(it) },
            MathFunction.Modulo to { (value, divisor) -> rest(value, divisor) },
            MathFunction.NaturalLogarithm to { logarithm(it.first(), plain(math.e)) },
            MathFunction.Logarithm to { (value, base) -> logarithm(value, base) },
            MathFunction.Exponential to { plain(power(math.e.toScalar(), it.first().value)) },
            MathFunction.Sine to { plain(sine(it.first().value)) },
            MathFunction.Cosine to { plain(cosine(it.first().value)) },
            MathFunction.Tangent to { plain(tangent(it.first().value)) },
            MathFunction.Cotangent to { plain(Scalar.One / tangent(it.first().value)) },
            MathFunction.Secant to { plain(Scalar.One / cosine(it.first().value)) },
            MathFunction.Cosecant to { plain(Scalar.One / sine(it.first().value)) },
            MathFunction.ArcSine to { angle(ratio(it.first()), RealFunction.ArcSine) },
            MathFunction.ArcCosine to { angle(ratio(it.first()), RealFunction.ArcCosine) },
            MathFunction.ArcTangent to { angle(it.first(), RealFunction.ArcTangent) },
            MathFunction.ArcCotangent to { angle(it.first(), RealFunction.ArcCotangent) },
            MathFunction.ArcSecant to { angle(ratio(reciprocal(it.first())), RealFunction.ArcCosine) },
            MathFunction.ArcCosecant to { angle(ratio(reciprocal(it.first())), RealFunction.ArcSine) },
            MathFunction.HyperbolicSine to {
                hyperbolic(it.first(), RealFunction.HyperbolicSine) { value -> hyperbolicSine(value) }
            },
            MathFunction.HyperbolicCosine to {
                hyperbolic(it.first(), RealFunction.HyperbolicCosine) { value -> hyperbolicCosine(value) }
            },
            MathFunction.HyperbolicTangent to { hyperbolicTangent(it.first()) },
            MathFunction.HyperbolicCotangent to { reciprocal(hyperbolicTangent(it.first())) },
            MathFunction.InverseHyperbolicSine to { hyperbolic(it.first(), RealFunction.InverseHyperbolicSine) },
            MathFunction.InverseHyperbolicCosine to { hyperbolic(it.first(), RealFunction.InverseHyperbolicCosine) },
            MathFunction.InverseHyperbolicTangent to { inverseTangent(it.first()) },
            MathFunction.InverseHyperbolicCotangent to { inverseTangent(reciprocal(it.first())) },
            MathFunction.GreatestCommonDivisor to { whole(it) { left, right -> left.gcd(right) } },
            MathFunction.LeastCommonMultiple to { whole(it, ::leastCommonMultiple) },
            MathFunction.Combinations to { counted(it, ::combinations) },
            MathFunction.Permutations to { counted(it, ::permutations) },
        )
    }

    /** The value of a [call]. An angle has the unit that the call asks for. */
    fun call(call: Call, arguments: List<Measure>): Measure {
        val sure = jumps?.let { context(math) { it.sure(call, arguments, ::comparable) } } ?: comparable(arguments)
        val result = functions.getValue(call.function)(sure)
        return if (call.function.signature == Signature.ToAngle) {
            Measure(result.value, result.dimension, Target.Unit(UnitExpression(listOf(call.angle ?: usualAngle))))
        } else {
            result
        }
    }

    private fun comparable(arguments: List<Measure>): List<Measure> =
        arguments.map { if (it === arguments.first()) it else it.turnedLike(arguments.first()) }

    /** The same amount in the unit of [first] if one of them counts turns and the other angles. */
    private fun Measure.turnedLike(first: Measure): Measure {
        val turned = arithmetic.turned(this, first)
        return if (turned == value) this else Measure(turned, dimension, first.source)
    }

    /** Applies [function] to the number that stands before the unit, so that 5 ft 7 in rounds to whole feet. */
    private fun inUnit(argument: Measure, function: (Scalar) -> Scalar): Measure {
        val size = quantities.sizeOf(argument)
        val number = (argument.value - argument.zero) / size
        return argument.withValue(function(number) * size + argument.zero)
    }

    context(_: RealMath)
    private fun rounded(argument: Measure, function: (Fraction) -> BigInteger): Measure =
        inUnit(argument) { function(it.real()).toFraction().toScalar() }

    /** The sample standard deviation. It is a difference, so on a scale it counts from the zero of the scale. */
    context(_: RealMath)
    private fun standardDeviation(arguments: List<Measure>): Measure {
        val first = arguments.first()
        return first.withValue((root(variance(arguments), 2) + first.zero).toScalar())
    }

    context(_: RealMath)
    private fun squaredDeviation(arguments: List<Measure>): Measure {
        val first = arguments.first()
        val two = Fraction.of(2)
        val source = first.unit?.raisedTo(two)?.let { Target.Unit(it) }
        return Measure(variance(arguments).toScalar(), first.dimension.power(two), source)
    }

    context(_: RealMath)
    private fun hypotenuse(sides: List<Measure>): Measure {
        val squares = sides.map { arithmetic.power(it, Fraction.of(2).toScalar()) }
        return arithmetic.rootOf(squares.reduce { sum, next -> arithmetic.sum(sum, next) }, 2)
    }

    context(_: RealMath)
    private fun anyRoot(value: Measure, degree: Fraction): Measure {
        val isWhole = degree.denominator == BigInteger.ONE
        val isOdd = isWhole && degree.numerator.testBit(0)
        return when {
            isWhole && degree.sign > 0 && degree <= Fraction.of(MAX_DEGREE) ->
                arithmetic.rootOf(value, degree.numerator.toInt())

            degree.sign == 0 -> fail(Reason.OutOfDomain)

            // An odd root of a negative number is real.
            isOdd && value.value.realOrNull()?.sign == -1 ->
                anyRoot(value.withValue(-value.value), degree).let { it.withValue(-it.value) }

            else -> arithmetic.power(value, (Fraction.One / degree).toScalar())
        }
    }

    /** What is left of the [value]; it has the sign of the [divisor]. */
    context(_: RealMath)
    private fun rest(value: Measure, divisor: Measure): Measure {
        val times = floor(arithmetic.quotient(value, divisor).value.real()).toFraction()
        return arithmetic.difference(value, arithmetic.product(divisor, plain(times)))
    }
}

/** The same kind of amount with another value. The calendar does not know how long it is. */
internal fun Measure.withValue(value: Scalar): Measure = Measure(value, dimension, source, zero)

private fun mean(arguments: List<Measure>): Scalar =
    arguments.map { it.value }.reduce(Scalar::plus) / Fraction.of(arguments.size)

/** The sample variance in base units. */
context(_: RealMath)
private fun variance(arguments: List<Measure>): Fraction {
    if (arguments.size < 2) fail(Reason.OutOfDomain)
    val mean = mean(arguments).real()
    val squares = arguments.map { it.value.real() - mean }.map { it * it }.reduce(Fraction::plus)
    return squares / Fraction.of(arguments.size - 1)
}

context(_: RealMath)
private fun sorted(arguments: List<Measure>): List<Scalar> = arguments.map { it.value }.sortedWith(lineOfNumbers)

context(_: RealMath)
private fun median(arguments: List<Measure>): Scalar {
    val values = sorted(arguments)
    return (values[(values.size - 1) / 2] + values[values.size / 2]) / Fraction.of(2)
}

context(_: RealMath)
private fun whole(arguments: List<Measure>, function: (BigInteger, BigInteger) -> BigInteger): Measure =
    plain(arguments.map { wholeNumber(it.value.real()) }.reduce(function).toFraction())

context(_: RealMath)
private fun hyperbolicTangent(argument: Measure): Measure =
    hyperbolic(argument, RealFunction.HyperbolicTangent) { hyperbolicSine(it) / hyperbolicCosine(it) }

context(_: RealMath)
private fun counted(arguments: List<Measure>, function: (Fraction, Fraction) -> BigInteger): Measure {
    val (all, some) = arguments.map { it.value.real() }
    return plain(function(all, some).toFraction())
}

/** Both parts of a number that has them. */
private fun Scalar.parts(): Scalar.Finite = this as? Scalar.Finite ?: fail(Reason.OutOfDomain)
