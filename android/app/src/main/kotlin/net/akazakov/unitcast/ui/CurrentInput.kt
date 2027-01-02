package net.akazakov.unitcast.ui

import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.UnitWord

private const val PICKS = "picks"
private const val STAGE = "stage"
private const val FORMULA = "formula"

/** What to calculate. [text] is `null` until the field reports its text. */
internal data class Input(
    val text: String? = null,
    val picks: List<PickedReading> = emptyList(),
    val stage: Stage = Stage.Typed,
    /** What the model has made of the [text]. The [picks] belong to it then. */
    val formula: String? = null,
    val revision: Int = 0,
) {
    /** What the engine calculates. */
    val query: String? get() = formula ?: text

    /** The same input, but it is calculated anew. */
    fun again() = copy(revision = revision + 1)
}

/** How the text got its last change. After any but [Typed], the next change starts a new query. */
internal enum class Stage { Typed, Opened, Example, Entered }

/** The [input], of which all but the text is [saved] when Android ends the process. The field saves its text. */
internal class CurrentInput(private val saved: SavedStateHandle) {
    val input: StateFlow<Input>
        field = MutableStateFlow(
            Input(
                picks = saved.get<Array<String>>(PICKS).orEmpty().mapNotNull(PickedReading::decoded),
                stage = saved.get<String>(STAGE)?.let(Stage::valueOf) ?: Stage.Typed,
                formula = saved[FORMULA],
            ),
        )

    fun change(edit: (Input) -> Input) {
        input.update(edit)
        saved[PICKS] = input.value.picks.map { it.encoded() }.toTypedArray()
        saved[STAGE] = input.value.stage.name
        saved[FORMULA] = input.value.formula
    }
}

/** The units that may follow the [text] of the [input], and what its formula means for the screen, or else the text. */
internal suspend fun Calculator.read(input: Input, text: String): Pair<List<UnitWord>?, Outcome> {
    val typed = calculate(text, if (input.formula == null) input.picks else emptyList())
    val interpreted = input.formula?.let { outcomeOf(it, calculate(it, input.picks), isInterpreted = true) }
    // The user may have switched off a language that the formula needs.
    return typed.units to (interpreted as? Outcome.Success ?: outcomeOf(text, typed))
}
