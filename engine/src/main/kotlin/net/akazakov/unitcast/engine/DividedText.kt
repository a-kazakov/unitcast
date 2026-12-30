package net.akazakov.unitcast.engine

import net.akazakov.unitcast.converter.Answer
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigInteger

private typealias Amounts = List<Pair<UnitExpression, Fraction>>

/** Writes an amount in several units, such as `5 ft 3 in`, so that it can be typed. */
internal class DividedText(
    private val numbers: NumberText,
    private val precisionOf: (UnitExpression) -> Precision,
    /** Whether a text that this user types has exactly these units. */
    private val hasUnits: (String, List<UnitExpression>) -> Boolean,
) {
    /** With symbols if they mean the same units to this user, and otherwise with full names, like the parsed line. */
    fun write(answer: Answer.Divided): String {
        val units = answer.units.map { it.unit }
        val amounts = units.zip(numbersIn(answer))
            .dropWhile { it.second.sign == 0 }
            .dropLastWhile { it.second.sign == 0 }
            .ifEmpty { listOf(units.last() to Fraction.Zero) }
        val isNegative = answer.amount.sign < 0
        val text = withSymbols(amounts, isNegative)
        val isClear = hasUnits(text, amounts.map { it.first })
        return if (isClear) text else sum(amounts, isNegative, areNeighbours = false, ::unitName)
    }

    private fun withSymbols(amounts: Amounts, isNegative: Boolean): String {
        // Amounts next to each other add up if each of them has one unit.
        val areNeighbours = amounts.all { (unit) ->
            unit.factors.singleOrNull()?.exponent == 1 && unitText(unit, isPlural = true).none { it in "·/" }
        }
        val hasSigns = areNeighbours && signOf(amounts.first().first) == null
        return sum(amounts, isNegative, areNeighbours) { unit, isPlural ->
            signOf(unit).takeIf { hasSigns } ?: unitText(unit, isPlural)
        }
    }

    private fun sum(
        amounts: Amounts,
        isNegative: Boolean,
        areNeighbours: Boolean,
        nameOf: (UnitExpression, Boolean) -> String,
    ): String {
        val sum = amounts.joinToString(if (areNeighbours) " " else " + ") { (unit, number) ->
            val text = numbers.format(number, Precision.Quantity)
            amountText(text, nameOf(unit, text != "1"))
        }
        return when {
            !isNegative -> sum
            areNeighbours || amounts.size == 1 -> "$MINUS$sum"
            else -> "$MINUS($sum)"
        }
    }

    private fun signOf(unit: UnitExpression): String? =
        unit.factors.singleOrNull()?.let { UnitData.definitionOf(it.unit).symbol.asPart }

    /** Only the last number is rounded. If it then makes one more of the unit before it, nothing is left. */
    private fun numbersIn(answer: Answer.Divided): List<Fraction> {
        val amount = answer.amount.absolute()
        val sizes = answer.units.map { it.size }
        val exact = divide(amount, sizes)
        val isRest = exact.dropLast(1).any { it.sign != 0 }
        val last = numbers.rounded(exact.last(), if (isRest) Precision.Rest else precisionOf(answer.units.last().unit))
        val next = sizes[sizes.lastIndex - 1]
        return if (last * sizes.last() < next) {
            exact.dropLast(1) + last
        } else {
            divide(amount - exact.last() * sizes.last() + next, sizes)
        }
    }

    private fun divide(amount: Fraction, sizes: List<Fraction>): List<Fraction> {
        var rest = amount
        val whole = sizes.dropLast(1).map { size ->
            val number = (rest / size).let { Fraction.of(it.numerator / it.denominator, BigInteger.ONE) }
            rest -= number * size
            number
        }
        return whole + rest / sizes.last()
    }
}
