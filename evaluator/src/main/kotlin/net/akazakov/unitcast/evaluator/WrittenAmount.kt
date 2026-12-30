package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.units.UnitData
import java.math.BigInteger

/**
 * Whether the user only wrote an amount down: a number with a unit, or a chain such as `5 ft 3 in`. An answer in the
 * same unit would then say nothing new. A calculation such as `5 km + 3 km` needs it.
 */
internal fun Node.isWrittenAmount(): Boolean {
    val body = if (this is Convert) value else this
    return body.isWrittenQuantity() || body.writtenParts().isNotEmpty()
}

/** The parts of an amount that is written in several units, possibly with a sign before all of them; else none. */
internal fun Node.writtenParts(): List<AmountPart> = when (this) {
    is Convert -> value.writtenParts()
    is Negate -> operand.writtenParts()
    is Binary -> chainOf(this)
    else -> emptyList()
}

private fun Node.isWrittenQuantity(): Boolean = when (this) {
    is Negate -> operand.isWrittenQuantity()
    is Quantity -> magnitude.isLiteral()
    else -> false
}

private fun Node.isLiteral(): Boolean = literal() != null

private fun Node.literal(): Fraction? = when (this) {
    is NumberLiteral -> Fraction.of(value)
    is Negate -> (operand as? NumberLiteral)?.let { -Fraction.of(it.value) }
    else -> null
}

/** The quantities that add up from the largest to the smallest, or none if [node] is no such chain. */
private fun chainOf(node: Node): List<AmountPart> = when (node) {
    is Quantity -> {
        val unit = node.unit.factors.singleOrNull()?.takeIf { it.exponent == 1 }?.unit
        val number = node.magnitude.literal()
        if (unit == null || number == null) emptyList() else listOf(AmountPart(number, unit))
    }

    is Binary if node.operator == Operator.Add && node.right is Quantity -> {
        val larger = chainOf(node.left)
        val smaller = chainOf(node.right)
        val isChain = larger.isNotEmpty() && smaller.isNotEmpty() && smaller.last().unit.follows(larger.last().unit)
        if (isChain) larger + smaller else emptyList()
    }

    else -> emptyList()
}

/**
 * Whether a unit can continue an amount in a [larger] one: a foot has exactly 12 inches, but 1 kg + 3 lb is a sum.
 * Units with different standards, such as two currencies, have no constant ratio.
 */
private fun CatalogUnit.follows(larger: CatalogUnit): Boolean {
    val whole = UnitData.definitionOf(larger).scale
    val part = UnitData.definitionOf(this).scale
    return dimension == larger.dimension && sizeRank < larger.sizeRank && part.currency == whole.currency &&
        (whole.factor / part.factor).denominator == BigInteger.ONE
}
