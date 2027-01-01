package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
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
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.unitSetOf
import net.akazakov.unitcast.units.usual

/** Whether a [unit] is a currency itself, and not a part of one, like a cent. */
internal fun isCurrency(unit: CatalogUnit): Boolean = UnitData.definitionOf(unit).scale.currency == unit.id

/** Whether a part of this unit needs an exchange rate. */
internal fun UnitExpression.hasMoney(): Boolean = factors.any { UnitData.definitionOf(it.unit).scale.currency != null }

internal fun Target.units(): List<UnitExpression> = when (this) {
    is Target.Unit -> listOf(expression)
    is Target.Units -> expressions
    is Target.Zone, is Target.Day -> emptyList()
    is Target.NumberBase, is Target.Written, Target.Percent, Target.Timestamp -> emptyList()
}

/** The [key] of a unit with the usual length, if it has no fixed one: all lengths have one button. */
public fun usualKeyOf(key: String): String = unitOf(key)?.usual()?.key() ?: key

/** The units that an [answer] is in. */
internal fun unitsOf(answer: Answer): List<UnitExpression> = when (answer) {
    is Answer.Quantity -> listOf(answer.unit)
    is Answer.FromNow -> listOf(answer.unit)
    is Answer.Combined -> answer.parts.map { it.unit }
    else -> emptyList()
}

/** The keys of [units] that one amount has together, and of their set if there is one. */
internal fun keysOf(units: List<UnitExpression>): List<String> =
    units.map { it.key() } + listOfNotNull(unitSetOf(units)?.key)

/** The units of this tree in the order of the query, the target included. */
internal fun Node.units(): List<UnitExpression> = when (this) {
    is Quantity -> magnitude.units() + unit
    is PerUnit -> value.units() + unit
    is Percent -> magnitude.units()
    is Negate -> operand.units()
    is Factorial -> operand.units()
    is Binary -> left.units() + right.units()
    is Call -> arguments.flatMap { it.units() }
    is Timestamp -> seconds.units()
    is Convert -> value.units() + target.units()
    is NumberLiteral, is ConstantValue, is DateValue, is TimeOfDay, is Moment -> emptyList()
}
