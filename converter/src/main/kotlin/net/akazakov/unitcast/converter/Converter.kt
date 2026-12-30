package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.evaluator.PointInTime
import net.akazakov.unitcast.evaluator.Result
import net.akazakov.unitcast.evaluator.realOrNull
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.compareTo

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

    private fun answersTo(amount: Amount, request: AnswerRequest): List<Answer> {
        val value = amount.value.realOrNull() ?: return unusualAnswers(amount, request.favourites, conversion)
        val answers = answersTo(amount, value, request)
        // The combined form goes right after the main answer, where it is always visible.
        val combined = if (amount.target == null) combinedFormOf(value, amount.dimension) else null
        return if (combined == null) answers else answers.take(1) + combined + answers.drop(1)
    }

    /** The evaluator gives an [amount] that is converted into the first of the [units]. */
    private fun divided(amount: Fraction, units: List<UnitExpression>): Answer.Divided {
        val parts = units.map {
            val size = checkNotNull(conversion.factorOf(it)) { "the evaluator needs all rates" }
            Answer.Divided.Part(it, size / conversion.turnFactor(units.first(), it))
        }
        return Answer.Divided(amount, parts.sortedWith { one, other -> other.size.compareTo(one.size) })
    }

    private fun answersTo(amount: Amount, value: Fraction, request: AnswerRequest): List<Answer> =
        when (val form = amount.target ?: amount.source) {
            is Target.Percent -> listOf(Answer.Percent(value * Fraction.of(100)))

            is Target.Units -> listOf(divided(value, form.expressions))

            is Target.NumberBase -> listOf(Answer.Digits(value, form.radix))

            null if amount.dimension.isNone -> listOf(Answer.Number(value))

            is Target.Unit, is Target.Zone, Target.Timestamp, null ->
                UnitChoice(conversion, amount, value, request.written, Scores(request.favourites)).answers()
        }
}
