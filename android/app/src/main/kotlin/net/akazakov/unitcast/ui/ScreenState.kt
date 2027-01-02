package net.akazakov.unitcast.ui

import androidx.compose.runtime.Immutable
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.calculation.ParsedLine
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.Response
import net.akazakov.unitcast.calculation.ShownAnswer
import net.akazakov.unitcast.calculation.UnitWord
import net.akazakov.unitcast.calculation.WordChoice
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.data.HistoryEntry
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
    /** Whether the model of the device is reading the text in the field. */
    val isAsking: Boolean = false,
    /** The units that one tap types; `null` until the first ones are known. */
    val units: List<UnitWord>? = null,
    val history: List<HistoryEntry> = emptyList(),
    /** The languages that a query may use, the most important one first; `null` until they are known. */
    val languages: List<String>? = null,
    /** What an empty field can be filled with, the most important first; `null` until the languages are known. */
    val examples: List<Example>? = null,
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
    val readings: List<PickedReading> = emptyList(),
    /** Whether every answer is for another meaning of the query, so that all of them must be there. */
    val hasManyTargets: Boolean = false,
    /** Whether [text] is not what the user has typed, but what the model of the device has made of it. */
    val isInterpreted: Boolean = false,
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
        Internal,
        ;

        /** The engine does not understand the text. It understands the others, and has no answer to them. */
        val isAboutText: Boolean get() = this <= IncompatibleUnits
    }
}

/** What one calculation means for the screen. */
internal sealed interface Outcome {
    data object Nothing : Outcome

    /** Not about the result: other units may follow the text now. */
    class Offer(val units: List<UnitWord>) : Outcome

    class Success(val result: Result) : Outcome

    /** The engine does not understand the text, and the model of the device reads it. */
    data object Asking : Outcome

    /** The text has no answer, but the user may still be typing. */
    data object Stale : Outcome

    /** The user has finished a text that has no answer. */
    class Failure(val problem: Problem) : Outcome
}

internal fun outcomeOf(text: String, calculation: Calculation, isInterpreted: Boolean = false): Outcome {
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
                isInterpreted,
            ),
        )

        is Response.Failure -> {
            val kind = kindOf(response.reason)
            val span = if (kind == Problem.Kind.Internal) Span(0, 0) else response.span
            Outcome.Failure(Problem(text, span, kind))
        }
    }
}

internal fun ScreenState.after(outcome: Outcome): ScreenState = when (outcome) {
    is Outcome.Offer -> copy(units = outcome.units)
    Outcome.Nothing -> copy(result = null, problem = null, isStale = false, isAsking = false)
    Outcome.Asking -> copy(problem = null, isStale = true, isAsking = true)
    Outcome.Stale -> copy(problem = null, isStale = true, isAsking = false)
    is Outcome.Success -> copy(result = outcome.result, problem = null, isStale = false, isAsking = false)
    is Outcome.Failure -> copy(problem = outcome.problem, isStale = true, isAsking = false)
}

private fun kindOf(reason: String): Problem.Kind = when (reason) {
    "incomplete" -> Problem.Kind.Unfinished
    "unknown_word" -> Problem.Kind.UnknownWord
    "invalid_number" -> Problem.Kind.InvalidNumber
    "missing_operator" -> Problem.Kind.MissingOperator
    "incompatible_units" -> Problem.Kind.IncompatibleUnits
    "too_complex" -> Problem.Kind.TooComplex
    "undefined" -> Problem.Kind.Undefined
    "out_of_domain" -> Problem.Kind.OutOfDomain
    "too_large" -> Problem.Kind.TooLarge
    "missing_rate" -> Problem.Kind.MissingRate
    "syntax" -> Problem.Kind.Syntax
    else -> Problem.Kind.Internal
}
