package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.unitSetOf

/** After this number a unit is in the singular. */
internal const val ONE = "1"

/** Writes an amount in several units, such as `5 ft 3 in`, so that it can be typed. */
internal class CombinedText(
    private val numbers: NumberText,
    /** Whether a text that this user types has exactly these units. */
    private val hasUnits: (String, List<UnitExpression>) -> Boolean,
) {
    /**
     * In the way of its set, or else with the usual symbols, if they mean the same units to this user, and otherwise
     * with full names, like the parsed line.
     */
    fun write(answer: Answer.Combined): String {
        val units = answer.parts.map { it.unit }
        return sequenceOf(asInSet(answer), withSymbols(answer)).filterNotNull().find { hasUnits(it, units) }
            ?: sum(answer, " + ") { number, unit -> amountText(number, unitName(unit, number != ONE)) }
    }

    private fun asInSet(answer: Answer.Combined): String? {
        val set = unitSetOf(answer.parts.map { it.unit }) ?: return null
        return sum(answer, if (set.isJoined) "" else " ") { number, unit ->
            val symbol = set.symbols[unit.key()] ?: unitText(unit, number != ONE)
            if (set.isJoined) number + symbol else amountText(number, symbol)
        }
    }

    private fun withSymbols(answer: Answer.Combined): String {
        // Amounts next to each other add up if each of them has one unit.
        val areNeighbours = answer.parts.map { it.unit }.all { unit ->
            unit.factors.singleOrNull()?.exponent == 1 && unitText(unit, isPlural = true).none { it in "·/" }
        }
        return sum(answer, if (areNeighbours) " " else " + ") { number, unit ->
            amountText(number, unitText(unit, number != ONE))
        }
    }

    private fun sum(
        answer: Answer.Combined,
        separator: String,
        write: (number: String, unit: UnitExpression) -> String,
    ): String {
        val sum = answer.parts.joinToString(separator) {
            write(numbers.format(it.number, Precision.Quantity), it.unit)
        }
        return when {
            !answer.isNegative -> sum
            '+' in separator && answer.parts.size > 1 -> "$MINUS($sum)"
            else -> "$MINUS$sum"
        }
    }
}
