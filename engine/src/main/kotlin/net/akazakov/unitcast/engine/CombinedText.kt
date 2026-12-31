package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.unitSetOf

/** An amount in several units as [text], where its [numbers] are, and the same for other programs. */
internal class WrittenSum(val text: String, val numbers: List<Span>, val plain: PlainAnswer)

/** Writes an amount in several units, such as `5 ft 3 in`, so that it can be typed. */
internal class CombinedText(
    private val numbers: NumberText,
    private val names: UnitText,
    /** Full names that mean the same units to this user. */
    private val clearNames: UnitNames,
    /** Whether a text that this user types has exactly these units. */
    private val hasUnits: (String, List<UnitExpression>) -> Boolean,
) {
    /**
     * In the way of its set, or else with the usual symbols, if they mean the same units to this user, and otherwise
     * with full names, like the parsed line, or with others for those that mean something else to this user.
     */
    fun write(answer: Answer.Combined): WrittenSum {
        val units = answer.parts.map { it.unit }
        return sequenceOf(asInSet(answer), withSymbols(answer), withNames(answer)).filterNotNull()
            .find { hasUnits(it.text, units) } ?: withNames(answer, clearNames)
    }

    private fun withNames(answer: Answer.Combined, these: UnitNames? = null): WrittenSum =
        sum(answer, " + ") { number, unit -> amountText(number.text, names.name(unit, number.place, these)) }

    private fun asInSet(answer: Answer.Combined): WrittenSum? {
        val set = unitSetOf(answer.parts.map { it.unit }) ?: return null
        val style = names.styleOf(set)
        return sum(answer, if (style.isJoined) "" else " ") { number, unit ->
            val symbol = style.symbols[unit.key()] ?: names.symbol(unit, number.place)
            if (style.isJoined) number.text + symbol else amountText(number.text, symbol)
        }
    }

    private fun withSymbols(answer: Answer.Combined): WrittenSum {
        // Amounts next to each other add up if each of them has one unit.
        val areNeighbours = answer.parts.map { it.unit }.all { unit ->
            unit.factors.singleOrNull()?.exponent == 1 && names.symbol(unit).none { it in "·/" }
        }
        return sum(answer, if (areNeighbours) " " else " + ") { number, unit ->
            amountText(number.text, names.symbol(unit, number.place))
        }
    }

    /** Each part starts with its number. */
    private fun sum(
        answer: Answer.Combined,
        separator: String,
        write: (number: WrittenNumber, unit: UnitExpression) -> String,
    ): WrittenSum {
        val isInParentheses = answer.isNegative && '+' in separator && answer.parts.size > 1
        val places = mutableListOf<Span>()
        val plainNumbers = mutableListOf<String>()
        val text = buildString {
            if (isInParentheses) append(MINUS).append('(')
            answer.parts.forEachIndexed { index, part ->
                if (index > 0) append(separator)
                val number = numbers.write(part.number, Precision.Quantity)
                val start = length
                // This sign belongs to the first number.
                val sign = if (index == 0 && answer.isNegative && !isInParentheses) "$MINUS" else ""
                append(sign)
                plainNumbers += sign.withPlainMinus() + number.plain
                places += Span(start, length + number.text.length)
                append(write(number, part.unit))
            }
            if (isInParentheses) append(')')
        }
        val plainText = places.zip(plainNumbers).foldRight(text) { (place, number), rest ->
            rest.replaceRange(place.start, place.end, number)
        }
        return WrittenSum(text, places, PlainAnswer(plainNumbers.singleOrNull(), plainText.withPlainMinus()))
    }
}
