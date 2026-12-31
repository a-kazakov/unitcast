package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Turning
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitDefinition
import net.akazakov.unitcast.units.turning

/**
 * How many base units this unit is, if it is a fixed number of them without a zero of its own, or else `null`. Units
 * that count turns are left out, because a turn as an angle is another number.
 */
internal fun UnitExpression.exactSize(): ExactNumber? {
    val sizes = factors.map { UnitData.definitionOf(it.unit).exactSize()?.power(Fraction.of(it.exponent)) }
    val product = sizes.fold<_, ExactNumber?>(ExactNumber.One) { product, size -> size?.let { product?.times(it) } }
    return product.takeIf { turning() != Turning.Cycle }
}

private fun UnitDefinition.exactSize(): ExactNumber? {
    val isFixed = scale.currency == null && scale.shift.sign == 0 && !traits.isLogarithmic
    val powerOfPi = ExactNumber.Pi.power(Fraction.of(scale.powerOfPi))
    return if (isFixed) powerOfPi?.times(ExactNumber.of(scale.withoutPi)) else null
}
