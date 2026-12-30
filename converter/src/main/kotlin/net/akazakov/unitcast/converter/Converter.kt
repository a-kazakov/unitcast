package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates

/**
 * Decides in which forms to show a result. It knows nothing about the query but what the evaluator says.
 *
 * The first answer is the main one: the form that the query asks for, if there is one. There is always at least one
 * answer, and no form appears twice.
 */
public class Converter(rates: ExchangeRates) {
    private val conversion = Conversion(rates)

    public fun answersTo(result: Result, request: AnswerRequest): List<Answer> {
        val answers = when (result) {
            is Amount -> answersTo(result, request.favourites)
            is PointInTime -> answersToMoment(result, request.now, request.here)
        }
        return answers.take(request.count)
    }

    private fun answersTo(amount: Amount, favourites: List<String>): List<Answer> =
        when (val form = amount.target ?: amount.source) {
            is Target.Percent -> listOf(Answer.Percent(amount.value * Fraction.of(100)))
            is Target.NumberBase -> listOf(Answer.Digits(amount.value, form.radix))
            null if amount.dimension.isNone -> listOf(Answer.Number(amount.value))
            is Target.Unit, is Target.Zone, Target.Timestamp, null -> UnitChoice(conversion, amount).answers(favourites)
        }
}
