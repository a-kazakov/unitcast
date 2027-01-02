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
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.FlowCollector
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.runningFold
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import net.akazakov.unitcast.UnitcastApplication
import net.akazakov.unitcast.calculation.Calculator
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.ShownAnswer
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.data.ExampleSource
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.data.Languages
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.model.Interpreter
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.random.Random

/** After this pause, an answered query enters the history. */
internal const val RECORD_MILLIS = 1_500L

private const val DRAW = "draw"

class UnitcastViewModel(
    private val calculator: Calculator,
    interpreter: Interpreter,
    private val userData: UserData,
    private val rates: Rates,
    private val languages: Languages,
    private val examples: ExampleSource,
    private val saved: SavedStateHandle,
) : ViewModel() {
    private val current = CurrentInput(saved)

    private val query = CurrentQuery(userData, saved)

    /** Its answer makes the calculation start anew, with the formula or for the usual message. */
    private val question = ModelQuestion(viewModelScope, interpreter) { phrase, formula ->
        current.change { if (it.text == phrase) it.copy(formula = formula).again() else it }
    }

    /** Draws the examples. It is the same until the app starts anew, also if Android ends the process in between. */
    private val draw: Int = saved[DRAW] ?: Random.nextInt().also { saved[DRAW] = it }

    /** How often the screen has become visible. The user may have chosen another country or format of numbers since. */
    private val starts = MutableStateFlow(0)

    /** The other parts of the state do not wait for the languages. */
    private val activeLanguages: Flow<List<String>?> =
        languages.active.map<List<String>, List<String>?> { it }.onStart { emit(null) }

    /** They are queries, so the first language of the queries decides. Until it is known, there are none. */
    private val drawnExamples: Flow<List<Example>?> =
        combine(languages.active, starts) { active, _ -> examples.draw(active.first(), draw) }
            .onStart<List<Example>?> { emit(null) }

    @OptIn(ExperimentalCoroutinesApi::class)
    val state: StateFlow<ScreenState> =
        combine(
            // `transformLatest` drops the result of every text that is not the current one any more.
            current.input.transformLatest { outcomes(it) }
                .runningFold(ScreenState()) { state, outcome -> state.after(outcome) },
            userData.history,
            activeLanguages,
            drawnExamples,
        ) { state, history, languages, examples ->
            state.copy(history = history, languages = languages, examples = examples)
        }
            .stateIn(viewModelScope, SharingStarted.Eagerly, ScreenState())

    init {
        viewModelScope.launch {
            // The units that are offered first change after a query, and not while the user types one.
            merge(userData.favourites.drop(1), userData.languageScores.drop(1))
                .collect { if (current.input.value.text.isNullOrBlank()) current.change(Input::again) }
        }
        // The background work downloads rates too.
        viewModelScope.launch { rates.downloaded.drop(1).collect { current.change(Input::again) } }
        viewModelScope.launch { languages.active.drop(1).collect { current.change(Input::again) } }
    }

    fun onTextChange(typed: String) {
        // Some keyboards delete only a half of an emoji. The library does not take the other half, so it gets a `?`.
        val text = typed.encodeToByteArray().decodeToString()
        val old = current.input.value
        when (old.text) {
            text -> Unit

            // The first text after a restart is the one that the rest was saved for.
            null -> current.change { it.copy(text = text) }

            else -> {
                question.drop()
                if (text.isBlank() || old.stage != Stage.Typed) query.startNext()
                current.change {
                    val picks = if (it.formula == null) userData.usage.move(it.picks, old.text, text) else emptyList()
                    Input(text, picks)
                }
            }
        }
    }

    /** The user says that the text is complete, or asks for the answer at this moment. */
    fun onDone() {
        query.recordAgain()
        current.input.value.text?.let(question::allow)
        current.change { if (it.stage == Stage.Example) it.again() else it.again().copy(stage = Stage.Entered) }
    }

    /** The user does not want to wait for the model. */
    fun onCancel() {
        question.drop()
        current.change(Input::again)
    }

    /** The [pick] is for the formula on the screen, and the user may have typed on since. */
    fun onPick(pick: PickedReading) {
        val result = state.value.result ?: return
        val shown = result.text
        current.change { old ->
            // The words of a formula have no place in another phrase.
            if (result.isInterpreted && old.formula != shown) return@change old
            val moved = userData.usage.move(listOf(pick), shown, old.query ?: shown)
            old.copy(picks = old.picks.filterNot { known -> moved.any { it.start == known.start } } + moved)
        }
    }

    fun onCopy(answer: ShownAnswer) {
        query.copy(answer.units)
        record(isCopied = true)
    }

    /** The caller puts the text of the [entry] of the history, or of an example, into the field. */
    fun onOpen(entry: HistoryEntry, isExample: Boolean = false) {
        record()
        query.startNext()
        question.drop()
        current.change { Input(entry.text, entry.picks, if (isExample) Stage.Example else Stage.Opened) }
    }

    /** Returns what brings the entries back. */
    fun onClearHistory(): () -> Unit {
        val cleared = userData.history.value
        userData.clearHistory()
        return { userData.restoreHistory(cleared) }
    }

    /** The screen is visible again: the time, the time zone and the rates may have changed. */
    fun onStart() {
        current.change(Input::again)
        starts.update { it + 1 }
        viewModelScope.launch { rates.refresh(LocalDate.now(ZoneOffset.UTC)) }
    }

    /** The user leaves the app, maybe for good. */
    fun onStop() {
        record()
        query.finish()
    }

    /**
     * Adds the current query to the history if [result] is its answer. An example is not a query of the user until its
     * text changes or an answer [is copied][isCopied].
     */
    fun record(result: Result? = state.value.result, isCopied: Boolean = false) {
        val shown = current.input.value
        val isOnlyExample = shown.stage == Stage.Example && !isCopied
        if (result == null || shown.query != result.text || isOnlyExample) return
        // Spaces at the start stay, because the places of the picks count them.
        val text = result.text.trimEnd().replace('\t', ' ')
        // The preferences may change, and the entry has to keep its meaning.
        val readings = result.readings
        val picks = (shown.picks.filterNot { it.isDefault } + readings).distinctBy { it.start }
        query.record(HistoryEntry(text, result.answers.first().label, picks), result.units, result.languages)
    }

    private suspend fun FlowCollector<Outcome>.outcomes(input: Input) {
        val text = input.text ?: return
        val (units, outcome) = calculator.read(input, text)
        units?.let { emit(Outcome.Offer(it)) }
        val kind = (outcome as? Outcome.Failure)?.problem?.kind
        val isEntered = input.stage == Stage.Entered
        when {
            outcome is Outcome.Success -> {
                question.drop()
                emit(outcome)
                if (!isEntered) delay(RECORD_MILLIS)
                record(outcome.result)
                if (isEntered) query.finish()
            }

            kind?.isAboutText == true && question.isAllowed(text) -> {
                emit(Outcome.Asking)
                question.ask()
            }

            kind == Problem.Kind.Internal || outcome == Outcome.Nothing || isEntered -> emit(outcome)

            else -> emit(Outcome.Stale)
        }
    }

    companion object {
        val Factory: ViewModelProvider.Factory = viewModelFactory {
            initializer {
                val services = application().services
                with(services) {
                    val saved = createSavedStateHandle()
                    UnitcastViewModel(calculator, interpreter, userData, rates, languages, examples, saved)
                }
            }
        }
    }
}

internal fun CreationExtras.application(): UnitcastApplication =
    this[ViewModelProvider.AndroidViewModelFactory.APPLICATION_KEY] as UnitcastApplication
