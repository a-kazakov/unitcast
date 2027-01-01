package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.simplified
import net.akazakov.unitcast.parser.core.tree.writtenFactors

/** Whether two amounts can be added. */
internal fun ValueType.fits(other: ValueType): Boolean = dimension == other.dimension &&
    (!isPart || other.takesParts) && (!other.isPart || takesParts)

/** A number of hundredths and an angle of a function keep their type only among their kind, and so does a part. */
internal fun sumType(left: ValueType, right: ValueType): ValueType = when {
    left.isPart -> if (right.isAngle) left.asQuantity() else right
    right.isPart -> if (left.isAngle) right.asQuantity() else left
    left.kind == ValueType.Kind.Percent || left.isAngle -> right
    else -> left
}

/** Whether a product with this has the type of the [other] factor. A ratio may cancel units of the other one. */
private fun ValueType.onlyScales(other: ValueType): Boolean = isPlain && (!isRatio || other.isAngle)

/**
 * The type of the product of two rates that have a dimension in common both ways, or else `null`. Only equal units
 * cancel: `5 blips/zork` times `6 zorklets/blip` is a number of zorklets for each zork. The [factor] is the type of the
 * right side, or of its inverse in a quotient.
 */
internal fun rateType(left: Operand, right: Operand, factor: ValueType): ValueType? {
    val isCrossed = left.type.denominators.any { it in factor.numerators } &&
        left.type.numerators.any { it in factor.denominators }
    if (!isCrossed) return null
    val sign = if (factor === right.type) 1 else -1
    val units = right.node.writtenFactors().map { it.copy(exponent = sign * it.exponent) }
    val written = UnitExpression((left.node.writtenFactors() + units).simplified()).valueType()
    val dimension = left.type.dimension * factor.dimension
    return ValueType.rate(dimension, written.numerators, written.denominators)
        .takeIf { written.dimension == dimension }
}

internal fun productType(left: ValueType, right: ValueType): ValueType = when {
    left.isPlain && right.isPlain && !left.isRatio && !right.isRatio -> ValueType.Number

    right.onlyScales(left) -> left

    left.onlyScales(right) -> right

    // A ratio only scales the other side, which stays the rate that its unit implies.
    right.isRatio && left.impliedRate != null -> left

    left.isRatio && right.impliedRate != null -> right

    else -> left * right
}

internal fun quotientType(left: ValueType, right: ValueType): ValueType = when {
    right.isPlain && !right.isRatio -> productType(left, right)
    else -> productType(left, right.power(-Fraction.One)).keeping(left, right)
}
