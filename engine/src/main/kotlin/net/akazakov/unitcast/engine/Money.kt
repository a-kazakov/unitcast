package net.akazakov.unitcast.engine

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.UnitData

/** Whether a [unit] is a currency itself, and not a part of one, like a cent. */
internal fun isCurrency(unit: CatalogUnit): Boolean = UnitData.definitionOf(unit).scale.currency == unit.id

/** Whether the value of this tree, or an answer to it, needs an exchange rate. */
internal fun Node.mentionsMoney(): Boolean = when (this) {
    is Quantity -> unit.hasMoney() || magnitude.mentionsMoney()
    is PerUnit -> unit.hasMoney() || value.mentionsMoney()
    is Percent -> magnitude.mentionsMoney()
    is Negate -> operand.mentionsMoney()
    is Factorial -> operand.mentionsMoney()
    is Binary -> left.mentionsMoney() || right.mentionsMoney()
    is Call -> arguments.any { it.mentionsMoney() }
    is Timestamp -> seconds.mentionsMoney()
    is Convert -> value.mentionsMoney()
    is NumberLiteral, is ConstantValue, is DateValue, is TimeOfDay, is Moment -> false
}

private fun UnitExpression.hasMoney(): Boolean = factors.any { UnitData.definitionOf(it.unit).scale.currency != null }
