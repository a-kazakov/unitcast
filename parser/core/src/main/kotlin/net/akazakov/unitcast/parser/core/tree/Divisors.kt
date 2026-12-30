package net.akazakov.unitcast.parser.core.tree

/**
 * The units below the line of a value, as far as they appear in the text. Equal units above and below cancel.
 *
 * Those without a dimension only apply if there is nothing to cancel them: one unit in the numerator.
 */
internal fun Node.divisors(): List<UnitFactor> {
    val (above, below) = unitFactors().partition { it.exponent > 0 }
    return if (above.size == 1) below else below.filterNot { it.unit.dimension.isNone }
}

/** The unit of a value, as far as it appears in the text: that of the left side of a sum. Each unit appears once. */
internal fun Node.unitFactors(): List<UnitFactor> = writtenFactors().simplified()

/** The same product with each unit in it once, and without those that cancel. */
internal fun List<UnitFactor>.simplified(): List<UnitFactor> {
    val exponents = groupBy { it.unit }.mapValues { (_, same) -> same.sumOf { it.exponent } }
    return distinctBy { it.unit }
        .map { it.copy(exponent = exponents.getValue(it.unit)) }
        .filter { it.exponent != 0 }
}

/**
 * Every unit that the text writes for a value, those that a division moves in the denominator with a negative exponent.
 */
internal fun Node.writtenFactors(): List<UnitFactor> = when (this) {
    is Quantity -> unit.factors

    is PerUnit -> value.writtenFactors() + unit.factors

    is Negate -> operand.writtenFactors()

    is Convert -> (target as? Target.Unit)?.takeIf { !isNumber }?.expression?.factors.orEmpty()

    is Binary -> when (operator) {
        // A plain number next to a ratio is no evidence of units.
        Operator.Add, Operator.Subtract ->
            if (right.writtenFactors().isEmpty()) emptyList() else left.writtenFactors()

        Operator.Multiply -> left.writtenFactors() + right.writtenFactors()

        Operator.Divide -> left.writtenFactors() + right.writtenFactors().map { it.copy(exponent = -it.exponent) }

        Operator.Power -> emptyList()
    }

    else -> emptyList()
}
