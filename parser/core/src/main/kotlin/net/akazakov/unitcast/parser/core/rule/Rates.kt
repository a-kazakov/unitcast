package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.foldedOrNull
import net.akazakov.unitcast.parser.core.tree.unitFactors
import net.akazakov.unitcast.parser.core.tree.writtenFactors

/** A longer number after a slash is not looked at. */
private const val MAX_DIVISOR_DIGITS = 1000

/** Whether [divisor] matches a denominator that is written in the text of [value]. */
public fun Algebra.cancels(value: Operand, divisor: Operand): Boolean =
    divisor.type.kind == ValueType.Kind.Quantity && divisor.type.dimension in value.type.denominators

/**
 * What the rate on one side amounts to over the other side, or else [value] divided by [duration]. A reading in
 * which the value is the rate goes before the others: `5/blip` for `3 z` are three blips if `z` can mean blips. If the
 * other side is in the unit above the line, it is what the rate counts: `8 z/blip` for `40 z` are five blips.
 * With [isPriceUnlikely] every other meaning of the text goes before a division by a price.
 */
public fun Algebra.spread(value: Operand, duration: Operand, isPriceUnlikely: Boolean = false): Outcome = when {
    value.isRateOf(duration) && duration.sideOf(value) == RateSide.Above -> divide(duration, value)
    value.isRateFor(duration) -> multiply(value, duration)
    duration.isRateFor(value) -> multiply(value, duration).asFallback()
    value.isRateOf(duration) -> divide(duration, value).asFallback()
    else -> divide(value, duration).asFallback(isUnlikely = isPriceUnlikely && duration.isPrice)
}

/** Whether a denominator of this rate, written or implied by its unit, is the [amount] or a factor of it. */
public fun Operand.isRateFor(amount: Operand): Boolean {
    val below = type.denominators + listOfNotNull(type.impliedRate?.denominator)
    // Of two rates of one kind, one is so many times the other.
    val factors = if (amount.type.dimension == type.dimension) emptyList() else amount.type.numerators
    return amount.type.kind == ValueType.Kind.Quantity && (factors + amount.type.dimension).any { it in below }
}

/** Whether the [amount] is what this rate counts, so that both together say how many of its denominator there are. */
public fun Operand.isRateOf(amount: Operand): Boolean {
    val above = if (type.denominators.isEmpty()) listOf(type.impliedRate?.numerator) else type.numerators
    return amount.type.kind == ValueType.Kind.Quantity && above.singleOrNull() == amount.type.dimension
}

/** Multiplies if a reading of [divisor] cancels a written denominator of [value], and divides otherwise. */
public fun Algebra.cancelOrDivide(value: Operand, divisor: Operand): Outcome = when {
    value.type.isMoment || divisor.type.kind != ValueType.Kind.Quantity -> incompatible
    cancels(value, divisor) -> multiply(value, divisor)
    else -> divide(value, divisor).asFallback(isUnlikely = divisor.isPrice)
}

/** Nobody divides by a price, so that a word that also has another meaning before one rather has that one. */
private val Operand.isPrice: Boolean
    get() = node.unitFactors().singleOrNull()?.unit?.standard != null

/**
 * Whether this is a rate that the [amount] uses as a whole: `5/blip`, `5 zorks / 3 blips` or `5 zorks / 12`. A word
 * between the two must not take only the part before the slash. The amount is what the rate is for, or else it leaves
 * at most the last divisor of the rate: `8 zorks` at `5 zorks / 3 blips`, but not `8 zorks` at
 * `5 zorks/blip / 2 whirls`, which divides the answer. An amount that cancels something of the left side after the rate
 * is no part of it either: `8 zorks/whirl` at `5 blips/zork` for `2 whirls`.
 */
public fun Operand.isWholeRateFor(amount: Operand): Boolean {
    val rate = node
    val rest = type.denominators.toMutableList().apply { amount.type.denominators.forEach(::remove) }
    return when {
        rate is Binary && (rate.operator != Operator.Divide || goesOnAfterRate(rate, amount)) -> false

        rate is Binary && rate.right.foldedOrNull(MAX_DIVISOR_DIGITS) != null -> rest.isEmpty() &&
            type.impliedRate == null

        rate is Binary || rate is Quantity || rate is PerUnit ->
            (type.denominators.isNotEmpty() && rest.size <= 1) || isRateFor(amount)

        else -> false
    }
}

/** Whether a factor follows a rate in this [rate], or a divisor that cancels a denominator of the [amount]. */
private fun Operand.goesOnAfterRate(rate: Binary, amount: Operand): Boolean {
    var rest = type.denominators
    return generateSequence(rate) { it.left as? Binary }.any { step ->
        val before = UnitExpression(step.left.writtenFactors()).valueType().denominators
        // The difference of two times of day has no written unit.
        val divisor = UnitExpression(step.right.writtenFactors()).valueType().numerators
            .ifEmpty { rest.toMutableList().apply { before.forEach(::remove) } }
        rest = before
        before.isNotEmpty() &&
            (step.operator == Operator.Multiply || divisor.any { it in amount.type.denominators })
    }
}

/** The sides of a rate. */
public enum class RateSide { Above, Below }

/** The side of the [rate] that is written in the unit of this amount, first below the line, or `null`. */
public fun Operand.sideOf(rate: Operand): RateSide? {
    val unit = node.unitFactors().singleOrNull()?.unit?.usual
    val exponents = rate.node.writtenFactors().filter { it.unit.usual == unit }.map { it.exponent }
    return when {
        exponents.any { it < 0 } -> RateSide.Below
        exponents.any { it > 0 } -> RateSide.Above
        else -> null
    }
}

/** An [amount] for one of the unit in which the text writes [value], or `null` if it writes none. */
public fun Algebra.perUnitOf(value: Operand, amount: Operand): Outcome? {
    val unit = value.node.unitFactors()
    val divisors = UnitExpression(unit.map { it.copy(exponent = -it.exponent) })
    return if (unit.isEmpty() || unit.any { it.exponent < 0 }) null else perUnit(amount, divisors)
}

/**
 * The [amount] for each one of the unit of [count], or for each one of a plain number. The total is of its type, or, if
 * the count is a rate, a rate for the same.
 */
public fun Algebra.totalOf(count: Operand, amount: Operand): Outcome {
    val counted = count.node.unitFactors().filter { it.exponent > 0 }
    val isRate = count.type.denominators.isNotEmpty()
    return if (counted.isEmpty()) {
        if (count.type.isPlain) multiply(count, amount) else incompatible
    } else {
        val divisors = UnitExpression(counted.map { it.copy(exponent = -it.exponent) })
        perUnit(amount, divisors).then { multiply(count, it) }.then {
            // An angle of a function for one unit is a quantity, as the line says.
            val hasOwnType = isRate || amount.type.kind == ValueType.Kind.Angle
            Outcome.Accepted(if (hasOwnType) it else Operand(it.node, amount.type))
        }
    }
}

/**
 * The total if one side is an amount for each and the other one says how many there are, or `null` for anything else.
 * An amount that is already a rate for the other side is no amount for each one of it.
 */
public fun Algebra.totalOfEach(left: Operand, right: Operand): Outcome? = when {
    right.isForEach && !right.isRateFor(left) -> totalOf(left, right)
    left.isForEach && !left.isRateFor(right) -> totalOf(right, left)
    else -> null
}
