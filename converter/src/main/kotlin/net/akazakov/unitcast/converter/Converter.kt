package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.realOrNull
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
            is Amount -> answersTo(result, request)
            is PointInTime -> answersToMoment(result, request.now, request.here)
        }
        return answers.take(request.count)
    }

    private fun answersTo(amount: Amount, request: AnswerRequest): List<Answer> =
        amount.value.realOrNull()?.let { answersTo(amount, it, request) }
            ?: unusualAnswers(amount, request.uses, conversion)

    private fun answersTo(amount: Amount, value: Fraction, request: AnswerRequest): List<Answer> =
        when (val form = amount.target ?: amount.source) {
            is Target.Percent -> listOf(Answer.Percent(value * Fraction.of(100)))

            // The evaluator converts the value into the first of these units.
            is Target.Units -> listOf(combinedAnswer(value, form.expressions, conversion))

            is Target.NumberBase -> listOf(Answer.Digits(value, form.radix))

            is Target.Written -> listOf(Answer.Written(value, form.notation))

            null if amount.dimension.isNone -> listOf(Answer.Number(value))

            is Target.Unit, is Target.Zone, is Target.Day, Target.Timestamp, null ->
                UnitChoice(conversion, amount, value, request).answers()
        }
}
