package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.unitFactors

/**
 * The [amount] for each one of the unit of [count], or for each one of a plain number. The total is of its type, or, if
 * the count is a rate, a rate for the same.
 */
public fun Algebra.totalOf(count: Operand, amount: Operand): Outcome {
    val counted = count.node.unitFactors().filter { it.exponent > 0 }
    val isRate = count.type.denominators.isNotEmpty()
    return if (count.type.isPlain) {
        multiply(count, amount).then { Outcome.Accepted(Operand(it.node, it.type)) }
    } else if (counted.isEmpty()) {
        incompatible
    } else {
        val divisors = UnitExpression(counted.map { it.copy(exponent = -it.exponent) })
        perUnit(amount, divisors).then { multiply(count, it) }.then {
            // An angle of a function for one unit is a quantity, as the line says.
            val hasOwnType = isRate || amount.type.kind == ValueType.Kind.Angle
            Outcome.Accepted(Operand(it.node, if (hasOwnType) it.type else amount.type))
        }
    }
}

/**
 * The total if one side is an amount for each and the other one says how many there are, or `null` for anything else.
 * An amount that is already a rate for the other side is no amount for each one of it, and a price says how many of
 * nothing: a word for `each` may also be a name for one piece. Two rates for the same do not
 * go together, such as `5 blips/zork` with `3 bloops/zork` for each, because nobody divides by it twice.
 */
public fun Algebra.totalOfEach(left: Operand, right: Operand): Outcome? = when {
    (left.isForEach || right.isForEach) && left.type.denominators.any { it in right.type.denominators } -> incompatible
    right.isForEachOf(left) -> totalOf(left, right)
    left.isForEachOf(right) -> totalOf(right, left)
    else -> null
}

private fun Operand.isForEachOf(count: Operand): Boolean = isForEach && !isRateFor(count) && !count.isPrice
