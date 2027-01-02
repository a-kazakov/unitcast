package net.akazakov.unitcast.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.calculation.ParsedLine
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.Response
import net.akazakov.unitcast.data.FakeRates
import net.akazakov.unitcast.data.FakeUsage
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.data.languagesFor
import net.akazakov.unitcast.model.Interpreter
import net.akazakov.unitcast.rates.ExchangeRates
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/** What the screen does with a query that only the model of the device understands. */
@OptIn(ExperimentalCoroutinesApi::class)
class InterpretedQueryTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val dispatcher = UnconfinedTestDispatcher()
    private val asked = mutableListOf<Pair<String, List<PickedReading>>>()
    private val rates = FakeRates()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.userData() = UserData(
        PreferenceDataStoreFactory.create(scope = backgroundScope) { folder.root.resolve("user.preferences_pb") },
        backgroundScope,
        FakeUsage,
    )

    private fun TestScope.model(
        saved: SavedStateHandle = SavedStateHandle(),
        data: UserData = userData(),
        interpreter: Interpreter,
    ) = UnitcastViewModel(::answer, interpreter, data, rates, languagesFor(data), { _, _ -> emptyList() }, saved)

    private suspend fun answer(text: String, picks: List<PickedReading>): Calculation {
        asked += text to picks
        val response = when {
            text == "fault" -> Response.Failure("internal", Span(0, 5))

            text == "huge" -> Response.Failure("too_large", Span(0, 4))

            "foo" in text -> Response.Failure("unknown_word", Span(0, 3))

            else -> Response.Answered(
                ParsedLine(text, emptyList()),
                emptyList(),
                listOf(quantity(text, "km")),
                usesRates = false,
                units = emptyList(),
                languages = emptySet(),
                readings = emptyList(),
                hasManyTargets = false,
            )
        }
        return Calculation(response, today, today, units = null)
    }

    /** What a new process gets. */
    private fun SavedStateHandle.copy() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    private fun UnitcastViewModel.texts() = state.value.history.map { it.text }

    private fun UnitcastViewModel.parsed() = state.value.result?.parsed?.text

    /** Presses Enter after the [text]. */
    private fun UnitcastViewModel.enter(text: String) {
        onTextChange(text)
        onDone()
    }

    @Test
    fun `a formula of the model is calculated and recorded instead of the phrase`() = runTest(dispatcher) {
        val phrases = mutableListOf<String>()
        val saved = SavedStateHandle()
        val data = userData()
        val interpreter = Interpreter { phrase ->
            phrases += phrase
            "5 km"
        }
        val model = model(saved, data, interpreter = interpreter)
        model.onTextChange("foo five")
        advanceTimeBy(2 * RECORD_MILLIS)
        assertEquals("only Enter asks the model", emptyList<String>(), phrases)
        model.onDone()
        assertEquals("5 km", model.parsed())
        assertEquals(true, model.state.value.result?.isInterpreted)
        assertFalse(model.state.value.isAsking)
        assertEquals(listOf("5 km"), model.texts())
        // Nothing that calculates anew asks again.
        model.onStart()
        model.onDone()
        val restored = model(saved.copy(), data) { error("There is a formula") }
        restored.onTextChange("foo five")
        assertEquals("5 km", restored.parsed())
        assertEquals(listOf("foo five"), phrases)

        model.onOpen(model.state.value.history.single())
        model.onTextChange("5 km")
        assertEquals(false, model.state.value.result?.isInterpreted)
        assertEquals(listOf("foo five"), phrases)
    }

    @Test
    fun `without a formula there is the usual message, and no entry`() = runTest(dispatcher) {
        val model = model(interpreter = { null })
        model.enter("foo")
        assertEquals(Problem("foo", Span(0, 3), Problem.Kind.UnknownWord), model.state.value.problem)
        assertFalse(model.state.value.isAsking)
        advanceTimeBy(2 * RECORD_MILLIS)
        assertEquals(emptyList<String>(), model.texts())
    }

    @Test
    fun `typing and Back end the work of the model`() = runTest(dispatcher) {
        var cancelled = 0
        val interpreter = Interpreter {
            try {
                awaitCancellation()
            } finally {
                cancelled++
            }
        }
        val model = model(interpreter = interpreter)
        model.enter("foo")
        assertTrue(model.state.value.isAsking)
        assertNull(model.state.value.problem)
        model.onCancel()
        assertEquals(1, cancelled)
        assertFalse(model.state.value.isAsking)
        assertEquals(Problem.Kind.UnknownWord, model.state.value.problem?.kind)

        model.onDone()
        assertTrue("another Enter asks again", model.state.value.isAsking)
        model.onTextChange("foo 2")
        assertEquals(2, cancelled)
        assertFalse(model.state.value.isAsking)
        assertNull(model.state.value.problem)
    }

    @Test
    fun `the model is not asked about a text that the engine understands, or cannot calculate`() = runTest(dispatcher) {
        val model = model(interpreter = { error("There is no need for the model") })
        listOf("5 km", "fault", "huge", "").forEach { model.enter(it) }
        assertEquals(listOf("5 km"), model.texts())
    }

    @Test
    fun `a picked reading belongs to the formula until the text changes`() = runTest(dispatcher) {
        val model = model(interpreter = { "5 oz" })
        model.enter("foo")
        val pick = PickedReading(2, 4, "fluid-ounce")
        model.onPick(pick)
        assertEquals("5 oz" to listOf(pick), asked.last())
        model.onTextChange("foo foo")
        // The screen may be a moment behind the text.
        model.onPick(pick)
        assertEquals("foo foo" to emptyList<PickedReading>(), asked.last())
    }

    @Test
    fun `new rates do not disturb the model, and ask it nothing`() = runTest(dispatcher) {
        var questions = 0
        val answer = CompletableDeferred<String?>()
        val model = model(
            interpreter = {
                questions++
                answer.await()
            },
        )
        model.enter("5 km")
        model.onTextChange("foo")
        rates.downloaded.value = ExchangeRates(today, emptyMap())
        assertEquals("nobody has pressed Enter after this text", 0, questions)
        model.onDone()
        rates.downloaded.value = ExchangeRates(today.plusDays(1), emptyMap())
        // The screen turns, and the user is impatient.
        model.onStop()
        model.onStart()
        model.onDone()
        assertTrue(model.state.value.isAsking)
        assertEquals("one Enter is one question", 1, questions)
        answer.complete("7 km")
        assertEquals("7 km", model.parsed())
        model.onStart()
        assertEquals(1, questions)
    }
}
