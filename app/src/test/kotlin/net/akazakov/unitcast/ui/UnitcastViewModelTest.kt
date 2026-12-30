package net.akazakov.unitcast.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.data.NoRates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.print.ParsedLine
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.LocalDate

@OptIn(ExperimentalCoroutinesApi::class)
class UnitcastViewModelTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val dispatcher = UnconfinedTestDispatcher()
    private val slow = CompletableDeferred<Unit>()
    private val asked = mutableListOf<Pair<String, List<PickedReading>>>()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private var clock = "00:00"

    private fun TestScope.userData(file: String = "user"): UserData {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("$file.preferences_pb")
        }
        return UserData(store, backgroundScope)
    }

    private fun TestScope.model(saved: SavedStateHandle = SavedStateHandle(), data: UserData = userData()) =
        UnitcastViewModel(::answer, data, NoRates(), saved)

    /** What a new process gets. */
    private fun SavedStateHandle.copy() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    private fun UnitcastViewModel.texts() = state.value.history.map { it.text }

    private suspend fun answer(text: String, picks: List<PickedReading>): Calculation {
        asked += text to picks
        if (text == "slow") slow.await()
        val error = when {
            text.trimEnd().endsWith("+") -> ParseError(Reason.Incomplete, Span(text.length, text.length))
            "foo" in text -> ParseError(Reason.UnknownWord, Span(text.indexOf("foo"), text.indexOf("foo") + 3))
            else -> null
        }
        val response = if (error != null) {
            Response.NotUnderstood(error)
        } else {
            Response.Answered(
                ParsedLine(text, emptyList()),
                emptyList(),
                listOf(quantity(if (text == "now") clock else text, "km")),
                usesRates = false,
            )
        }
        return Calculation(response, LocalDate.of(2026, 12, 29))
    }

    @Test
    fun `a result of an earlier text never replaces a later one`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("slow")
        model.onTextChange("1")
        slow.complete(Unit)
        runCurrent()
        assertEquals("1", model.state.value.result?.text)
    }

    @Test
    fun `an unfinished query keeps the last answer and is dimmed after a pause`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        listOf("1 +", "1 foo").forEach { text ->
            model.onTextChange(text)
            advanceTimeBy(DIM_MILLIS - 1)
            assertFalse(model.state.value.isStale)
            model.onTextChange("$text ")
            advanceTimeBy(DIM_MILLIS - 1)
            assertFalse("typing on starts the pause again", model.state.value.isStale)
            advanceTimeBy(2)
            assertTrue(model.state.value.isStale)
            assertEquals("1", model.state.value.result?.text)
            advanceTimeBy(100 * DIM_MILLIS)
            assertNull(model.state.value.problem)
            model.onTextChange("1")
            assertFalse(model.state.value.isStale)
        }
    }

    @Test
    fun `an error appears on Enter only and stays until the text changes`() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val model = model(saved)
        val problem = Problem("1 foo", Span(2, 5), Problem.Kind.UnknownWord)
        model.onTextChange("1 foo")
        advanceTimeBy(100 * DIM_MILLIS)
        assertNull(model.state.value.problem)
        model.onDone()
        assertEquals(problem, model.state.value.problem)

        // The user leaves the app and comes back.
        model.record()
        model.onStart()
        advanceTimeBy(100 * DIM_MILLIS)
        assertEquals(problem, model.state.value.problem)

        val restored = model(saved.copy(), userData("restored"))
        restored.onStart()
        restored.onTextChange("1 foo")
        assertEquals(problem, restored.state.value.problem)

        model.onTextChange("1 foo 2")
        advanceTimeBy(100 * DIM_MILLIS)
        assertNull(model.state.value.problem)
    }

    @Test
    fun `Enter reports an unfinished query`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("5 +")
        model.onDone()
        assertEquals(Problem("5 +", Span(3, 3), Problem.Kind.Unfinished), model.state.value.problem)
    }

    @Test
    fun `every Enter asks for the present moment`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("now")
        listOf("10:00", "10:01", "10:02").forEach { time ->
            clock = time
            model.onDone()
            assertEquals(time, model.state.value.result?.answers?.single()?.number)
            assertEquals(listOf(HistoryEntry("now", "$time km")), model.state.value.history)
        }
    }

    @Test
    fun `an empty field shows nothing`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.onTextChange("")
        assertNull(model.state.value.result)
    }

    @Test
    fun `a picked reading stays while the user types on and after a restart`() = runTest(dispatcher) {
        val pick = PickedReading(2, 4, "1*fluid-ounce^1")
        val saved = SavedStateHandle()
        val model = model(saved)
        model.onTextChange("8 oz")
        model.onPick(pick)
        model.onTextChange("8 oz in")
        assertEquals("8 oz in" to listOf(pick), asked.last())
        model(saved.copy(), userData("restored")).onTextChange("8 oz in")
        assertEquals("8 oz in" to listOf(pick), asked.last())
        model.onTextChange("9 oz in")
        assertEquals("9 oz in" to listOf(pick), asked.last())
        model.onTextChange("9 lb in")
        assertEquals("9 lb in" to emptyList<PickedReading>(), asked.last())
    }

    @Test
    fun `the history keeps the place of a picked reading`() = runTest(dispatcher) {
        val pick = PickedReading(3, 5, "1*fluid-ounce^1")
        val model = model()
        model.onTextChange(" 8 oz ")
        model.onPick(pick)
        model.record()
        val entry = model.state.first { it.history.isNotEmpty() }.history.single()
        assertEquals(HistoryEntry(" 8 oz", " 8 oz  km", listOf(pick)), entry)
    }

    @Test
    fun `a query enters the history after a pause, and its later versions replace it`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        advanceTimeBy(RECORD_MILLIS - 1)
        assertEquals(emptyList<String>(), model.texts())
        advanceTimeBy(2)
        assertEquals(listOf("1"), model.texts())
        listOf("1 k", "1 km", "1 km +", "1 km + 2").forEach {
            model.onTextChange(it)
            advanceTimeBy(10 * RECORD_MILLIS)
        }
        assertEquals(listOf("1 km + 2"), model.texts())
    }

    @Test
    fun `copy, clear and leaving the app do not wait for the pause`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.onCopy(quantity("1", "km"))
        assertEquals(listOf("1"), model.texts())
        // The clear button and a stop of the app call `record`.
        model.onTextChange("1 2")
        model.record()
        model.onTextChange("")
        model.onTextChange("3")
        model.record()
        assertEquals(listOf("3", "1 2"), model.texts())
    }

    @Test
    fun `after Enter, a change of the text starts a new entry`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.onDone()
        model.onDone()
        assertEquals(listOf("1"), model.texts())
        model.onTextChange("1 2")
        advanceTimeBy(2 * RECORD_MILLIS)
        model.onTextChange("1 2 3")
        model.onDone()
        assertEquals(listOf("1 2 3", "1"), model.texts())
    }

    @Test
    fun `a query from the history moves to the top, and its changes are a new entry`() = runTest(dispatcher) {
        val model = model()
        listOf("1", "2", "").forEach {
            model.onTextChange(it)
            model.onDone()
        }
        assertEquals(listOf("2", "1"), model.texts())
        model.onOpen(HistoryEntry("1", "1 km"))
        model.onTextChange("1")
        advanceTimeBy(2 * RECORD_MILLIS)
        assertEquals(listOf("1", "2"), model.texts())
        model.onTextChange("1 3")
        advanceTimeBy(2 * RECORD_MILLIS)
        assertEquals(listOf("1 3", "1", "2"), model.texts())
    }

    @Test
    fun `the same query goes on after a restart`() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val data = userData()
        val model = model(saved, data)
        model.onTextChange("1")
        model.record()
        val restored = model(saved.copy(), data)
        restored.onTextChange("1")
        restored.onTextChange("1 2")
        restored.record()
        assertEquals(listOf("1 2"), restored.texts())
    }

    @Test
    fun `a cleared history stays empty until the user goes on`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.record()
        assertEquals(listOf("1"), model.texts())
        model.onClearHistory()
        model.record()
        model.onStart()
        advanceTimeBy(2 * RECORD_MILLIS)
        assertEquals(emptyList<String>(), model.texts())
        model.onDone()
        assertEquals(listOf("1"), model.texts())
    }

    @Test
    fun `a reading is picked for the text that has been typed on`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("8 oz")
        model.onTextChange("foo 8 oz")
        model.onPick(PickedReading(2, 4, "1*fluid-ounce^1"))
        assertEquals("foo 8 oz" to listOf(PickedReading(6, 8, "1*fluid-ounce^1")), asked.last())
    }

    @Test
    fun `only an answered query enters the history`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.onTextChange("1 +")
        model.record()
        assertEquals(0, model.state.value.history.size)
        model.onTextChange("1 ")
        model.record()
        model.state.first { it.history.isNotEmpty() }
        assertEquals(listOf("1"), model.state.value.history.map { it.text })
    }
}
