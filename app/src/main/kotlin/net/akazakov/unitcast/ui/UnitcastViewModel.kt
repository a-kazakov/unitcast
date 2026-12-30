package net.akazakov.unitcast.ui

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.CreationExtras
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.akazakov.unitcast.UnitcastApplication
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.keptAfterEdit
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.engine.ShownAnswer
import java.time.LocalDate
import java.time.ZoneOffset

/**
 * How long the user has to pause before an error is shown. The place of an error does not tell whether the next
 * characters repair it: `now + 3` is wrong as a whole until its unit is there.
 */
internal const val PAUSE_MILLIS = 1_000L

private const val PICKS = "picks"

class UnitcastViewModel(
    private val calculator: Calculator,
    private val userData: UserData,
    private val rates: Rates,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val input = MutableStateFlow(
        Input(picks = saved.get<Array<String>>(PICKS).orEmpty().mapNotNull(PickedReading::decoded)),
    )

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ScreenState> =
        combine(
            // `transformLatest` drops the result of every text that is not the current one any more.
            input.transformLatest { outcomes(it) }
                .runningFold(ScreenState()) { state, outcome -> state.after(outcome) },
            userData.history,
        ) { state, history -> state.copy(history = history) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ScreenState())

    fun onTextChange(text: String) = change { old ->
        when (old.text) {
            text -> old

            // The first text after a restart comes with the picks that were saved for it.
            null -> Input(text, old.picks)

            else -> Input(text, old.picks.keptAfterEdit(old.text, text))
        }
    }

    /** The user says that the text is complete. */
    fun onDone() {
        change { it.copy(isFinished = true) }
        remember()
    }

    fun onPick(pick: PickedReading) = change { old ->
        old.copy(picks = old.picks.filterNot { it.start == pick.start && it.end == pick.end } + pick)
    }

    fun onCopy(answer: ShownAnswer) {
        answer.key?.let(userData::countPick)
        remember()
    }

    /** The caller puts the text of the [entry] into the field. */
    fun onOpen(entry: HistoryEntry) {
        remember()
        change { Input(entry.text, entry.picks) }
    }

    fun onClearHistory() = userData.clearHistory()

    /** The screen is visible again: the time, the time zone and the rates may have changed. */
    fun onStart() {
        change { it.copy(revision = it.revision + 1) }
        viewModelScope.launch {
            if (rates.refresh(LocalDate.now(ZoneOffset.UTC))) change { it.copy(revision = it.revision + 1) }
        }
    }

    /** Adds the current query to the history if it has an answer. */
    fun remember() {
        val result = state.value.result ?: return
        val answer = result.answers.firstOrNull() ?: return
        val current = input.value
        // Spaces at the start stay, because the places of the picks count them.
        val text = result.text.trimEnd()
        if (current.text == result.text) userData.remember(HistoryEntry(text, answer.text, current.picks))
    }

    private fun change(edit: (Input) -> Input) {
        input.update(edit)
        saved[PICKS] = input.value.picks.map { it.encoded() }.toTypedArray()
    }

    private suspend fun FlowCollector<Outcome>.outcomes(input: Input) {
        if (input.text.isNullOrBlank()) return emit(Outcome.Nothing)
        val outcome = outcomeOf(input.text, calculator.calculate(input.text, input.picks))
        if (outcome is Outcome.Failure && !input.isFinished) {
            emit(Outcome.Unfinished)
            delay(PAUSE_MILLIS)
        }
        emit(outcome)
    }

    /** What to calculate. [text] is `null` until the field reports its text. */
    private data class Input(
        val text: String? = null,
        val picks: List<PickedReading> = emptyList(),
        val isFinished: Boolean = false,
        val revision: Int = 0,
    )

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val services = application().services
                UnitcastViewModel(services.calculator, services.userData, services.rates, createSavedStateHandle())
            }
        }

        private fun CreationExtras.application() =
            this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as UnitcastApplication
    }
}
