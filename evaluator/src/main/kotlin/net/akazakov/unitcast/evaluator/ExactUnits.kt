package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.dimension

private val fullTurn = ExactNumber.Pi * ExactNumber.of(Fraction.of(2))

/** What the [conversion] does, without any rounding. Its rates of currencies are decimal numbers, which are exact. */
internal class ExactUnits(private val conversion: Conversion) {
    /** How many base units one [unit] is, or `null` if it is not a fixed number of them. */
    fun sizeOf(unit: UnitExpression): ExactNumber? =
        unit.factors.fold<_, ExactNumber?>(ExactNumber.One) { product, factor ->
            sizeOf(factor)?.power(Fraction.of(factor.exponent))?.let { product?.times(it) }
        }

    private fun sizeOf(factor: UnitFactor): ExactNumber? {
        val definition = UnitData.definitionOf(factor.unit)
        val scale = definition.scale
        val withoutPi = when {
            definition.traits.isLogarithmic -> null
            scale.currency == null -> scale.withoutPi
            else -> conversion.factorOf(UnitData.expression(factor.unit.id)).takeIf { scale.powerOfPi == 0 }
        }
        val powerOfPi = ExactNumber.Pi.power(Fraction.of(scale.powerOfPi))
        return withoutPi?.let { powerOfPi?.times(ExactNumber.of(it)) }
    }

    /** The [number] of turns or angles in the unit [from] as the unit [to] counts them. */
    fun turned(number: ExactNumber, from: UnitExpression?, to: UnitExpression?): ExactNumber? =
        when (val power = conversion.powerOfTurn(from, to)) {
            0 -> number
            else -> fullTurn?.power(Fraction.of(power))?.let { number * it }
        }

    /** The [value] in base units from the zero of this [unit]. One of the inverse dimension becomes its reciprocal. */
    fun stepIn(value: Exact, unit: UnitExpression): ExactNumber? {
        val turned = value.amount?.let { turned(it, value.unit, unit) }
        val amount = if (unit.dimension() == value.dimension) turned else ExactNumber.One.dividedBy(turned)
        return amount?.minus(zeroOf(unit))
    }

    fun zeroOf(unit: UnitExpression): ExactNumber = ExactNumber.of(conversion.zeroOf(unit))
}
