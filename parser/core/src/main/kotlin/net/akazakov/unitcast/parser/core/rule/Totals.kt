package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.unitFactors

/** The [amount] for each one of the unit of [count], or for each one of a plain number. The total is of its type. */
public fun Algebra.totalOf(count: Operand, amount: Operand): Outcome {
    val counted = count.node.unitFactors()
    return when {
        count.type.isPlain -> multiply(count, amount)

        counted.isEmpty() || counted.any { it.exponent < 0 } -> incompatible

        else -> {
            val divisors = UnitExpression(counted.map { it.copy(exponent = -it.exponent) })
            perUnit(amount, divisors).then { multiply(count, it) }.then {
                // An angle of a function for one unit is a quantity, as the line says.
                Outcome.Accepted(if (amount.type.kind == ValueType.Kind.Angle) it else Operand(it.node, amount.type))
            }
        }
    }
}

/**
 * The total if one side is an amount with a word for `each` behind it, and the other one says how many there are: a
 * number, or so many of something that is counted and not measured. The amount must say nothing about these things
 * itself. Anything else could mean several things and is incompatible.
 */
internal fun Algebra.totalOfEach(left: Operand, right: Operand): Outcome {
    val (amount, count) = if (left.isForEach) left to right else right to left
    val isCount = count.type.isPlain || (count.isCounted && !amount.mentions(count))
    return if (isCount && !count.isForEach) totalOf(count, amount) else incompatible
}

/** Whether this is so many of something that is counted and not measured. */
public val Operand.isCounted: Boolean
    get() = node.unitFactors().let { units -> units.isNotEmpty() && units.all { it.unit.isCounted && it.exponent > 0 } }

private fun Operand.mentions(count: Operand): Boolean =
    node.unitFactors().any { it.unit.dimension == count.type.dimension }
