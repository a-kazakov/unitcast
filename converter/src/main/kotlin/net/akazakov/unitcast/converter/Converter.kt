package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates

/**
 * Decides in which forms to show a result. It knows nothing about the query but its units and what the evaluator says.
 *
 * The first answer is the main one. If the query asks for a form, it is the only one. There is always at least one
 * answer, and no form appears twice.
 */
public class Converter(rates: ExchangeRates) {
    private val conversion = Conversion(rates)

    public fun answersTo(result: Result, request: AnswerRequest): List<Answer> {
        val answers = when (result) {
            is Amount -> withCombined(answersTo(result, request), result)
            is PointInTime -> answersToMoment(result, request.now, request.here)
        }
        return answers.take(request.count)
    }

    /** The combined form goes right after the main answer, where it is always visible. */
    private fun withCombined(answers: List<Answer>, amount: Amount): List<Answer> {
        val combined = if (amount.target == null) combinedFormOf(amount.value, amount.dimension) else null
        return if (combined == null) answers else answers.take(1) + combined + answers.drop(1)
    }

    private fun answersTo(amount: Amount, request: AnswerRequest): List<Answer> =
        when (val form = amount.target ?: amount.source) {
            is Target.Percent -> listOf(Answer.Percent(amount.value * Fraction.of(100)))

            is Target.NumberBase -> listOf(Answer.Digits(amount.value, form.radix))

            null if amount.dimension.isNone -> listOf(Answer.Number(amount.value))

            is Target.Unit, is Target.Zone, Target.Timestamp, null ->
                UnitChoice(conversion, amount, request.written, Scores(request.favourites)).answers()
        }
}
