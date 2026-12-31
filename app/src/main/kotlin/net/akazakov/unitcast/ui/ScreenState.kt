package net.akazakov.unitcast.ui

import androidx.compose.runtime.Immutable
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.engine.UnitWord
import net.akazakov.unitcast.engine.WordChoice
import net.akazakov.unitcast.evaluator.EvaluationError
import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.print.ParsedLine
import java.time.LocalDate

/** Everything that the screen shows, except the text in the field, which belongs to the field. */
@Immutable
data class ScreenState(
    /** The last useful result; `null` if the field is empty. It stays while the user is in the middle of a query. */
    val result: Result? = null,
    /** What is wrong with the text in the field, once the user has finished it. */
    val problem: Problem? = null,
    /** Whether [result] belongs to an earlier text and must not look like the answer to the current one. */
    val isStale: Boolean = false,
    /** The units that one tap types; `null` until the first ones are known. */
    val units: List<UnitWord>? = null,
    val history: List<HistoryEntry> = emptyList(),
    /** The languages that a query may use, the most important one first; `null` until they are known. */
    val languages: List<String>? = null,
)

/** The answers to the query [text]. */
@Immutable
class Result(
    val text: String,
    val parsed: ParsedLine,
    val words: List<WordChoice>,
    val answers: List<ShownAnswer>,
    /** The date of the exchange rates, if the answers depend on them and they are older than yesterday. */
    val oldRatesDate: LocalDate?,
    /** Keys of the units of the query. */
    val units: List<String> = emptyList(),
    /** The languages of the query. */
    val languages: Set<String> = emptySet(),
    /** What its ambiguous words mean. */
    val readings: List<ReadingChoice> = emptyList(),
    /** Whether every answer is for another meaning of the query, so that all of them must be there. */
    val hasManyTargets: Boolean = false,
)

/** An error at [span] of the query [text]. */
@Immutable
data class Problem(val text: String, val span: Span, val kind: Kind) {
    enum class Kind {
        Unfinished,
        UnknownWord,
        InvalidNumber,
        MissingOperator,
        Syntax,
        IncompatibleUnits,
        TooComplex,
        Undefined,
        OutOfDomain,
        TooLarge,
        MissingRate,
    }
}

/** What one calculation means for the screen. */
internal sealed interface Outcome {
    data object Nothing : Outcome

    /** Not about the result: other units may follow the text now. */
    class Offer(val units: List<UnitWord>) : Outcome

    class Success(val result: Result) : Outcome

    /** The text has no answer, but the user may still be typing. */
    data object Stale : Outcome

    /** The user has finished a text that has no answer. */
    class Failure(val problem: Problem) : Outcome
}

internal fun outcomeOf(text: String, calculation: Calculation): Outcome {
    if (text.isBlank()) return Outcome.Nothing
    return when (val response = calculation.response) {
        is Response.Answered -> Outcome.Success(
            Result(
                text,
                response.parsed,
                response.alternatives,
                response.answers,
                calculation.ratesDate.takeIf { response.usesRates && it < calculation.today.minusDays(1) },
                response.units,
                response.languages,
                response.readings,
                response.hasManyTargets,
            ),
        )

        is Response.NotUnderstood -> Outcome.Failure(Problem(text, response.error.span, kindOf(response.error)))

        is Response.NotComputable -> Outcome.Failure(Problem(text, response.error.span, kindOf(response.error)))
    }
}

internal fun ScreenState.after(outcome: Outcome): ScreenState = when (outcome) {
    Outcome.Nothing -> copy(result = null, problem = null, isStale = false)
    is Outcome.Offer -> copy(units = outcome.units)
    Outcome.Stale -> copy(problem = null, isStale = true)
    is Outcome.Success -> copy(result = outcome.result, problem = null, isStale = false)
    is Outcome.Failure -> copy(problem = outcome.problem, isStale = true)
}

private fun kindOf(error: ParseError): Problem.Kind = when (error.reason) {
    Reason.Incomplete -> Problem.Kind.Unfinished
    Reason.UnknownWord -> Problem.Kind.UnknownWord
    Reason.InvalidNumber -> Problem.Kind.InvalidNumber
    Reason.MissingOperator -> Problem.Kind.MissingOperator
    Reason.Syntax -> Problem.Kind.Syntax
    Reason.IncompatibleUnits -> Problem.Kind.IncompatibleUnits
    Reason.TooComplex -> Problem.Kind.TooComplex
}

private fun kindOf(error: EvaluationError): Problem.Kind = when (error.reason) {
    EvaluationError.Reason.Undefined -> Problem.Kind.Undefined
    EvaluationError.Reason.OutOfDomain -> Problem.Kind.OutOfDomain
    EvaluationError.Reason.TooLarge -> Problem.Kind.TooLarge
    EvaluationError.Reason.MissingRate -> Problem.Kind.MissingRate
}
