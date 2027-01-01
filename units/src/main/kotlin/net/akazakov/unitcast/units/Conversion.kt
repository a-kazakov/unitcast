package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression

/** How this unit measures turns; `null` if it does not. */
public fun UnitExpression.turning(): Turning? =
    factors.mapNotNull { UnitData.definitionOf(it.unit).traits.turning }.distinct().singleOrNull()

/** The sizes of units on a day with these [rates], calculated with this [pi]. */
public class Conversion(private val rates: ExchangeRates, private val pi: Fraction = Pi) {
    private val fullTurn = pi * Fraction.of(2)

    /** How many base units one [expression] is, or `null` if a currency has no rate. */
    public fun factorOf(expression: UnitExpression): Fraction? =
        expression.factors.fold<_, Fraction?>(Fraction.One) { product, factor ->
            val size = sizeOf(UnitData.definitionOf(factor.unit).scale)
            if (product == null || size == null) null else product * size.pow(factor.exponent)
        }

    /**
     * Where the scale of the [expression] has its zero, in base units. Only a unit that stands alone has a zero of
     * its own; in a product, a degree is just a step.
     */
    public fun zeroOf(expression: UnitExpression): Fraction {
        val scale = expression.factors.singleOrNull()?.takeIf { it.exponent == 1 }
            ?.let { UnitData.definitionOf(it.unit).scale }
        return if (scale == null) Fraction.Zero else scale.shift * scale.factorWith(pi)
    }

    /** What a value in [from] has to be multiplied by for [to], because one counts turns and the other angles. */
    public fun turnFactor(from: UnitExpression?, to: UnitExpression?): Fraction =
        when (val power = powerOfTurn(from, to)) {
            0 -> Fraction.One
            else -> fullTurn.pow(power)
        }

    /** The same factor as a power of a full turn in radians. */
    public fun powerOfTurn(from: UnitExpression?, to: UnitExpression?): Int {
        val source = from?.turning()
        val target = to?.turning()
        return when {
            source == null || target == null || source == target -> 0
            source == Turning.Angle -> -from.turns()
            else -> from.turns()
        }
    }

    /** The exponent of the turns in a unit: 1 for revolutions a minute, -1 for minutes a revolution. */
    private fun UnitExpression.turns(): Int =
        factors.filter { UnitData.definitionOf(it.unit).traits.turning != null }.sumOf { it.exponent }

    private fun sizeOf(scale: Scale): Fraction? = when (val currency = scale.currency) {
        null -> scale.factorWith(pi)
        else -> rates.perDollar(currency)?.let { scale.factorWith(pi) / Fraction.of(it) }
    }
}
