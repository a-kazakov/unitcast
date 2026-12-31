package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.units.Conversion

/** The functions of the [Evaluator] for plain fractions, as long as what they return is a fraction too. */
internal class FractionFunctions(conversion: Conversion) {
    private val functions by lazy { Functions(Arithmetic(conversion), Quantities(conversion), FractionsOnly) }

    fun factorial(operand: Exact, step: Int): ExactNumber? =
        fractionOf(operand)?.let { exactly { factorial(it, step).toFraction() } }

    fun call(node: Call, arguments: List<Exact>): ExactNumber? {
        val fractions = arguments.mapNotNull(::fractionOf).takeIf { it.size == arguments.size }
        return fractions?.let { exactly { functions.call(node, it.map { plain(it.toScalar()) }).value.realOrNull() } }
    }

    private fun fractionOf(value: Exact): Fraction? = value.takeIf { it.isPlain }?.number?.fraction

    private inline fun exactly(calculate: () -> Fraction?): ExactNumber? = try {
        calculate()?.let(ExactNumber::of)
    } catch (_: CalculationException) {
        null
    }
}

/** Ends every calculation that needs more than fractions. */
private object FractionsOnly : RealMath {
    override val pi: Fraction get() = fail(Reason.OutOfDomain)
    override val e: Fraction get() = fail(Reason.OutOfDomain)
    override val rootDigits: Int get() = fail(Reason.OutOfDomain)
    override val exactBits: Int get() = fail(Reason.OutOfDomain)
    override val powerDigits: Int get() = fail(Reason.OutOfDomain)
    override val noise: Fraction = Fraction.Zero

    override fun of(value: Fraction): Real = fail(Reason.OutOfDomain)

    override fun logarithm(value: Fraction): Real = fail(Reason.OutOfDomain)
}
