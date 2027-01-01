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
 * The total if the text says with a word for `each` that one side is the amount for each one of the other side, or
 * `null` for anything else. The word stands behind the amount, or between both of them, so that it can also stand
 * behind the number of things: `5 blips each at 3 bloops`. Which side is the amount:
 *
 * 1. the only one that is a price, or a rate of one, because nobody counts money;
 * 2. the one on the right if the word stands behind it;
 * 3. the one that does not count things if the other one does;
 * 4. the one on the right if only that is a rate, or if [isAmountLast], as after `at`;
 * 5. the one on the left.
 *
 * A rate for the other side, or of it, is no amount for each one of it, but is applied as a rate. Two rates for the
 * same do not go together, such as `5 blips/zork` with `3 bloops/zork` for each, because nobody divides by it twice. A
 * number without a unit does not say of what there are so many, as the word may also be a name for one piece.
 */
public fun Algebra.totalOfEach(left: Operand, right: Operand, isAmountLast: Boolean = false): Outcome? = when {
    !left.isForEach && !right.isForEach -> null

    left.isRateWith(right) || right.isRateWith(left) -> null

    left.type.denominators.any { it in right.type.denominators } -> incompatible

    else -> {
        val amount = amountOf(left, right, isAmountLast)
        val count = if (amount === left) right else left
        val isNumber = count.isForEach && count.type.isPlain
        if (amount == null || isNumber) null else totalOf(count, amount).unlessRate(count, amount)
    }
}

/** Another meaning of a word may be what a rate on one of the sides is for, and then it goes first. */
private fun Outcome.unlessRate(count: Operand, amount: Operand): Outcome =
    if (count.isAnyRate || amount.isAnyRate) asFallback() else this

private fun amountOf(left: Operand, right: Operand, isLast: Boolean): Operand? = when {
    left.isMoney && right.isMoney -> null
    left.isMoney -> left
    right.isMoney || right.isForEach -> right
    left.isCount != right.isCount -> if (left.isCount) right else left
    isLast || (right.isAnyRate && !left.isAnyRate) -> right
    else -> left
}

/** Whether a side of this rate is the [other] value. */
private fun Operand.isRateWith(other: Operand): Boolean = isRateFor(other) || isRateOf(other)

internal val Operand.isAnyRate: Boolean get() = type.denominators.isNotEmpty() || type.impliedRate != null

/** Whether this is an amount of money, also one for a period or for anything else. */
public val Operand.isMoney: Boolean get() = node.unitFactors().any { it.exponent > 0 && it.unit.standard != null }

/** Whether this says how many things there are, also in a period. */
private val Operand.isCount: Boolean
    get() = node.unitFactors().filter { it.exponent > 0 }.let { above ->
        above.isNotEmpty() && above.all { it.unit.isCounted }
    }
