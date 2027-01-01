package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.realOrNull
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion

/**
 * The number of this answer for another [result] of the same query, which was calculated with more digits, as the
 * [conversion] was. `null` if the answer is not one ordinary number.
 */
public fun Answer.numberFor(result: Result, conversion: Conversion): Fraction? {
    val amount = result as? Amount
    val value = amount?.value?.realOrNull() ?: return null
    fun numberIn(unit: UnitExpression): Fraction? {
        val reference = formOf(amount.target) ?: formOf(amount.source)
        return (Numbers(conversion, amount, value, reference).answerIn(Form(unit)) as? Answer.Quantity)?.amount
    }
    return when (this) {
        is Answer.Number -> value

        is Answer.Percent -> value * Fraction.of(100)

        is Answer.Quantity -> numberIn(unit)

        is Answer.Combined -> parts.singleOrNull()?.let { numberIn(it.unit) }

        is Answer.Digits, is Answer.Written, is Answer.FromNow, is Answer.LocalTime, is Answer.Polar, is Answer.Unix,
        is Answer.Unusual,
        ->
            null
    }
}
