package net.akazakov.unitcast.parser.core.tree

import net.akazakov.unitcast.parser.core.Fraction
import kotlin.math.abs

/** Longer numbers are not parts of one that somebody writes. */
private const val MAX_PART_DIGITS = 100

/**
 * The exact value of a tree of plain numbers, negations and the four basic operations, or `null` if there is
 * anything else in it, if it divides by zero, or if a number in it has more than [maxDigits] digits.
 */
public fun Node.foldedOrNull(maxDigits: Int = Int.MAX_VALUE): Fraction? = when (this) {
    is NumberLiteral -> value.takeIf { it.precision().toLong() + abs(it.scale()) <= maxDigits }?.let(Fraction::of)
    is Negate -> operand.foldedOrNull(maxDigits)?.unaryMinus()
    is Binary -> foldedOrNull(this, maxDigits)
    else -> null
}

private fun foldedOrNull(node: Binary, maxDigits: Int): Fraction? {
    val left = node.left.foldedOrNull(maxDigits)
    val right = left?.let { node.right.foldedOrNull(maxDigits) }
    return when {
        left == null || right == null -> null
        node.operator == Operator.Add -> left + right
        node.operator == Operator.Subtract -> left - right
        node.operator == Operator.Multiply -> left * right
        node.operator == Operator.Divide && right.sign != 0 -> left / right
        else -> null
    }
}

/** Whether this is a tree of plain numbers with a value below one, that is, a part of one. */
public fun Node.isBelowOne(): Boolean = foldedOrNull(MAX_PART_DIGITS)?.let { (it - Fraction.One).sign < 0 } == true
