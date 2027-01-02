package net.akazakov.unitcast.model

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.FormulaReader
import net.akazakov.unitcast.calculation.Response
import net.akazakov.unitcast.model.LocalModel.Reply
import net.akazakov.unitcast.model.LocalModel.Status
import kotlin.time.Duration
import kotlin.time.measureTimedValue

/** Turns a phrase that the engine does not understand into a formula that it answers, or returns `null`. */
fun interface Interpreter {
    suspend fun formulaOf(phrase: String): String?
}

/** What became of one [phrase], for the page that finds out what goes wrong on a phone. */
data class Attempt(
    val phrase: String,
    /** What the model wrote. */
    val formula: String?,
    /** `null` if the user got an answer. */
    val refusal: Refusal?,
    val details: String,
    val time: Duration,
)

/**
 * Asks the [model] once. It only translates: its formula must have no number of its own, and the engine must answer it.
 */
class ModelInterpreter(
    private val model: LocalModel,
    private val reader: () -> FormulaReader,
    private val calculator: Calculator,
    private val isOn: suspend () -> Boolean,
    private val template: suspend () -> String,
) : Interpreter {
    /** The latest first. They are only in the memory: a phrase that was not understood leaves no trace. */
    val attempts: StateFlow<List<Attempt>>
        field = MutableStateFlow(emptyList<Attempt>())

    override suspend fun formulaOf(phrase: String): String? {
        val (outcome, time) = measureTimedValue { interpret(phrase) }
        val (formula, refusal, details) = outcome
        attempts.update { (listOf(Attempt(phrase, formula, refusal, details, time)) + it).take(MOST_ATTEMPTS) }
        // No part of the phrase: other apps may read the log of some phones.
        val kind = details.takeIf { refusal == Refusal.Failed || refusal == Refusal.NotStarted }.orEmpty()
        Log.i("Unitcast", "Model: ${refusal?.label ?: "formula"} $kind (${time.inWholeMilliseconds} ms)")
        return formula.takeIf { refusal == null }
    }

    private suspend fun interpret(phrase: String): Outcome {
        val missing = when {
            !isOn() -> Outcome(null, Refusal.Off)

            else -> when (val status = model.status()) {
                Status.Available -> null
                Status.Downloadable -> Outcome(null, Refusal.NotDownloaded)
                Status.Downloading -> Outcome(null, Refusal.Downloading)
                Status.Unavailable -> Outcome(null, Refusal.NoModel)
                is Status.Failed -> Outcome(null, Refusal.NotStarted, status.cause)
            }
        }
        if (missing != null) return missing
        val instruction = instructionOf(template(), reader().words())
        return when (val reply = model.answer(instruction, phrase)) {
            is Reply.None -> Outcome(null, reply.reason, reply.details)
            is Reply.Text -> check(phrase, formulaIn(reply.text))
        }
    }

    private suspend fun check(phrase: String, formula: String): Outcome {
        if (formula.isEmpty() || formula == REFUSED) return Outcome(formula, Refusal.ByModel)
        val foreign = reader().foreignNumbers(phrase, formula)
        val response = calculator.calculate(formula, emptyList()).response
        return when {
            foreign.isNotEmpty() -> Outcome(formula, Refusal.ForeignNumber, foreign.joinToString())
            response is Response.Failure -> Outcome(formula, Refusal.NoAnswer, response.reason)
            else -> Outcome(formula, null)
        }
    }

    private data class Outcome(val formula: String?, val refusal: Refusal?, val details: String = "")

    private companion object {
        const val MOST_ATTEMPTS = 50
        const val REFUSED = "REFUSE"
    }
}

/** The instruction asks for one line. */
private fun formulaIn(text: String): String = text.trim().lineSequence().first().trim()
