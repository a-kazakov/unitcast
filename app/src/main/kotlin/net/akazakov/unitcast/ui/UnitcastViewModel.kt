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

/** After this pause, answers to an earlier text are dimmed if the new text has none. */
internal const val DIM_MILLIS = 1_000L

/** After this pause, an answered query enters the history. */
internal const val RECORD_MILLIS = 1_500L

private const val PICKS = "picks"
private const val STAGE = "stage"
private const val RECORDED = "recorded"

class UnitcastViewModel(
    private val calculator: Calculator,
    private val userData: UserData,
    private val rates: Rates,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val input = MutableStateFlow(
        Input(
            picks = saved.get<Array<String>>(PICKS).orEmpty().mapNotNull(PickedReading::decoded),
            stage = saved.get<String>(STAGE)?.let(Stage::valueOf) ?: Stage.Typed,
        ),
    )

    /** The history entry of the query that the user is typing: a later version of the query replaces it. */
    private var recorded: HistoryEntry? = saved.get<String>(RECORDED)?.let(HistoryEntry::decoded)
        set(value) {
            field = value
            saved[RECORDED] = value?.encoded()
        }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ScreenState> =
        combine(
            // `transformLatest` drops the result of every text that is not the current one any more.
            input.transformLatest { outcomes(it) }
                .runningFold(ScreenState()) { state, outcome -> state.after(outcome) },
            userData.history,
        ) { state, history -> state.copy(history = history) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ScreenState())

    fun onTextChange(text: String) {
        val old = input.value
        when (old.text) {
            text -> Unit

            // The first text after a restart is the one that the rest was saved for.
            null -> change { it.copy(text = text) }

            else -> {
                if (text.isBlank() || old.stage != Stage.Typed) recorded = null
                change { Input(text, it.picks.keptAfterEdit(old.text, text)) }
            }
        }
    }

    /** The user says that the text is complete, or asks for the answer at this moment. */
    fun onDone() {
        // After the history was cleared, the query may enter it again.
        if (recorded !in userData.history.value) recorded = null
        change { it.copy(stage = Stage.Entered, revision = it.revision + 1) }
    }

    /** The [pick] is for the formula on the screen, and the user may have typed on since. */
    fun onPick(pick: PickedReading) {
        val shown = state.value.result?.text ?: return
        change { old ->
            val moved = listOf(pick).keptAfterEdit(shown, old.text ?: shown)
            old.copy(picks = old.picks.filterNot { known -> moved.any { it.start == known.start } } + moved)
        }
    }

    fun onCopy(answer: ShownAnswer) {
        answer.key?.let(userData::countPick)
        record()
    }

    /** The caller puts the text of the [entry] into the field. */
    fun onOpen(entry: HistoryEntry) {
        record()
        recorded = null
        change { Input(entry.text, entry.picks, Stage.Opened) }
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
    fun record() {
        state.value.result?.let(::record)
    }

    private fun record(result: Result) {
        val current = input.value
        // Spaces at the start stay, because the places of the picks count them.
        val text = result.text.trimEnd().replace('\t', ' ')
        val entry = HistoryEntry(text, result.answers.first().text, current.picks)
        if (current.text == result.text && entry != recorded) {
            userData.remember(entry, replaced = recorded)
            recorded = entry
        }
    }

    private fun change(edit: (Input) -> Input) {
        input.update(edit)
        saved[PICKS] = input.value.picks.map { it.encoded() }.toTypedArray()
        saved[STAGE] = input.value.stage.name
    }

    private suspend fun FlowCollector<Outcome>.outcomes(input: Input) {
        if (input.text.isNullOrBlank()) return emit(Outcome.Nothing)
        val outcome = outcomeOf(input.text, calculator.calculate(input.text, input.picks))
        val isEntered = input.stage == Stage.Entered
        when {
            outcome is Outcome.Success -> {
                emit(outcome)
                if (!isEntered) delay(RECORD_MILLIS)
                record(outcome.result)
            }

            isEntered -> {
                emit(outcome)
            }

            else -> {
                emit(Outcome.Unfinished)
                delay(DIM_MILLIS)
                emit(Outcome.Stale)
            }
        }
    }

    /** What to calculate. [text] is `null` until the field reports its text. */
    private data class Input(
        val text: String? = null,
        val picks: List<PickedReading> = emptyList(),
        val stage: Stage = Stage.Typed,
        val revision: Int = 0,
    )

    /** How the text got its last change. After [Opened] and [Entered], the next change starts a new query. */
    private enum class Stage { Typed, Opened, Entered }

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
