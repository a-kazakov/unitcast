package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigDecimal

private val half = Fraction.of(1, 2)

/** The error of a number of the machine as a part of it, and the largest one that a screen hardly ever shows. */
private val machineError = Fraction.of(BigDecimal("1e-13"))
private val largestMachineError = Fraction.of(BigDecimal("1e-6"))

/** The same for the second calculation, which has 60 digits. */
private val longError = Fraction.of(BigDecimal("1e-40"))

private val nearestWhole = { number: Fraction -> roundHalfAway(number).toFraction() }

/** The functions whose value jumps, and the place of the jump that is the nearest one to a number. */
private val jumps: Map<MathFunction, (Fraction) -> Fraction> = mapOf(
    MathFunction.Floor to nearestWhole,
    MathFunction.Ceiling to nearestWhole,
    MathFunction.Truncate to nearestWhole,
    MathFunction.Modulo to nearestWhole,
    MathFunction.Round to { floor(it).toFraction() + half },
    MathFunction.Sign to { Fraction.Zero },
)

/**
 * Keeps the errors of an arithmetic from deciding on which side of a jump a number is: the ratio of the logarithms of
 * 16 and 2 is 4, neither a little more nor a little less. A number close to a jump is replaced by its [exact] value.
 *
 * If it has none, it is calculated [again] with other digits. Where both results are clearly on the same side, or are
 * the same because nothing was rounded, the side is sure. If not, the screen gets the result with more digits, or the
 * place of the jump if that is what they mean. But if all digits must be right, as a [doubt] says, the calculation
 * fails.
 */
internal class Jumps(
    private val quantities: Quantities,
    private val exact: ExactEvaluator,
    private val doubt: Fraction?,
    private val again: (Node) -> Measure?,
) {
    /** Nobody knows how many [digits] are right, but if one half of them is wrong, nothing else is sure either. */
    constructor(quantities: Quantities, conversion: Conversion, digits: Int?, again: (Node) -> Measure?) : this(
        quantities,
        ExactEvaluator(conversion),
        digits?.let { Fraction.of(BigDecimal.ONE.movePointLeft(it / 2)) },
        again,
    )

    /**
     * The [arguments] of the [call] with sure values where they matter. The function sees them as [comparable] ones,
     * and so are those that this returns.
     */
    context(_: RealMath)
    fun sure(call: Call, arguments: List<Measure>, comparable: (List<Measure>) -> List<Measure>): List<Measure> {
        val known = comparable(arguments)
        val jump = jumps[call.function]?.let { nearest -> jumpAt(known, nearest) } ?: return known
        val exactOnes = call.arguments.zip(known, ::exactly)
        return if (null in exactOnes) decided(call, known, jump, comparable) else exactOnes.filterNotNull()
    }

    /** The [nearest] jump, or `null` if it is not close. */
    context(_: RealMath)
    private fun jumpAt(arguments: List<Measure>, nearest: (Fraction) -> Fraction): Fraction? =
        numberOf(arguments)?.let { number -> nearest(number).takeIf { isClose(number, it) } }

    context(_: RealMath)
    private fun decided(
        call: Call,
        known: List<Measure>,
        jump: Fraction,
        comparable: (List<Measure>) -> List<Measure>,
    ): List<Measure> {
        val number = checkNotNull(numberOf(known))
        val others = call.arguments.mapNotNull(again).takeIf { it.size == known.size }?.let(comparable)
        val other = others?.let { numberOf(it) }
        val distance = ((other ?: number) - jump).absolute()
        val isSure = other != null && (number - other).absolute() <= distance * half
        return when {
            isSure -> known
            doubt != null -> fail(Reason.OutOfDomain)
            distance <= if (other == null) jump.absolute() * machineError else longError -> known.at(jump)
            else -> others ?: known
        }
    }

    /** How many times the second argument is in the first one, or else its unit. A function looks at this number. */
    context(_: RealMath)
    private fun numberOf(arguments: List<Measure>): Fraction? {
        val first = arguments.first()
        val step = stepOf(arguments)
        return if (step.isZero) null else ((first.value - first.zero) / step).withoutNoise().realOrNull()
    }

    private fun stepOf(arguments: List<Measure>): Scalar =
        arguments.getOrNull(1)?.value ?: quantities.sizeOf(arguments.first()).toScalar()

    /** These arguments as if the first one were at the [jump]. */
    private fun List<Measure>.at(jump: Fraction): List<Measure> =
        listOf(first().withValue(stepOf(this) * jump + first().zero)) + drop(1)

    private fun isClose(number: Fraction, jump: Fraction): Boolean {
        val distance = (number - jump).absolute()
        val size = if (number.absolute() < Fraction.One) Fraction.One else number.absolute()
        return distance <= if (doubt == null) largestMachineError else doubt * size
    }

    private fun exactly(node: Node, argument: Measure): Measure? {
        val unit = argument.unit
        val number = exact.numberOf(node, unit)?.fraction
        return number?.let { argument.withValue((if (unit == null) it else it * quantities.factorOf(unit)).toScalar()) }
    }
}
