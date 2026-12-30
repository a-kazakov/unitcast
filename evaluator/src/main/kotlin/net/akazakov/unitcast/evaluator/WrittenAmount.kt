package net.akazakov.unitcast.evaluator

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
 * same unit would then be redundant. A calculation such as `5 km + 3 km` needs it.
 */
internal fun Node.isWrittenAmount(): Boolean {
    val body = if (this is Convert) value else this
    return body.isWrittenQuantity() || body.smallestPart() != null
}

/** The last unit of an amount that is written in several units, possibly with a sign before all of them. */
internal fun Node.smallestPart(): CatalogUnit? = when (this) {
    is Convert -> value.smallestPart()
    is Negate -> operand.smallestPart()
    is Binary -> smallestUnitOfChain(this)
    else -> null
}

private fun Node.isWrittenQuantity(): Boolean = when (this) {
    is Negate -> operand.isWrittenQuantity()
    is Quantity -> magnitude.isLiteral()
    else -> false
}

private fun Node.isLiteral(): Boolean = this is NumberLiteral || (this is Negate && operand is NumberLiteral)

/**
 * The last unit of quantities that add up from the largest to the smallest, or `null` if [node] is not such a chain.
 */
private fun smallestUnitOfChain(node: Node): CatalogUnit? = when (node) {
    is Quantity if node.magnitude.isLiteral() -> node.unit.factors.singleOrNull()?.takeIf { it.exponent == 1 }?.unit

    is Binary if node.operator == Operator.Add -> {
        val larger = smallestUnitOfChain(node.left)
        val smaller = smallestUnitOfChain(node.right).takeIf { node.right is Quantity }
        smaller?.takeIf { larger != null && it.follows(larger) }
    }

    else -> null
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
