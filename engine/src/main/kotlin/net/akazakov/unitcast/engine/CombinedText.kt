package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.unitSetOf

/** An amount in several units as [text], where its [numbers] are, and the same for other programs. */
internal class WrittenSum(val text: String, val numbers: List<Span>, val plain: PlainAnswer)

/** Writes the full name of a unit after a number at this place, with the space between them. */
internal typealias FullNames = (UnitExpression, UnitPlace) -> String

/** Writes an amount in several units, such as `5 ft 3 in`. */
internal class CombinedText(
    private val numbers: NumberText,
    private val names: UnitText,
    private val fullNames: FullNames,
) {
    /** In the way of its set, or else with the usual symbols. */
    fun write(answer: Answer.Combined): WrittenSum = asInSet(answer) ?: withSymbols(answer)

    /** With full names, like the parsed line. */
    fun named(answer: Answer.Combined): WrittenSum =
        sum(answer, separatorOf(answer)) { number, unit -> number.text + fullNames(unit, number.place) }

    private fun asInSet(answer: Answer.Combined): WrittenSum? {
        val set = unitSetOf(answer.parts.map { it.unit }) ?: return null
        val style = names.styleOf(set)
        // Without the largest unit, signs such as `1′ 22.2″` are those of another quantity.
        val hasSigns = answer.parts.first().unit.key() == set.units.first().id
        return sum(answer, if (style.isJoined) "" else " ") { number, unit ->
            val own = style.symbols[unit.key()]?.takeIf { hasSigns || it.any(Char::isLetter) }
            val symbol = own ?: names.symbol(unit, number.place)
            if (style.isJoined) number.text + symbol else amountText(number.text, symbol)
        }
    }

    private fun withSymbols(answer: Answer.Combined): WrittenSum =
        sum(answer, separatorOf(answer)) { number, unit -> amountText(number.text, names.symbol(unit, number.place)) }

    /** Amounts next to each other add up if each of them has one unit. */
    private fun separatorOf(answer: Answer.Combined): String {
        val areNeighbours = answer.parts.map { it.unit }.all { unit ->
            unit.factors.singleOrNull()?.exponent == 1 && names.symbol(unit).none { it in "·/" }
        }
        return if (areNeighbours) " " else " + "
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
