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
import org.junit.Assert.assertNull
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

    private fun TestScope.model(
        saved: SavedStateHandle = SavedStateHandle(),
        file: String = "user",
    ): UnitcastViewModel {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("$file.preferences_pb")
        }
        return UnitcastViewModel(::answer, UserData(store, backgroundScope), NoRates(), saved)
    }

    private suspend fun answer(text: String, picks: List<PickedReading>): Calculation {
        asked += text to picks
        if (text == "slow") slow.await()
        val error = when {
            text.endsWith("+") -> ParseError(Reason.Incomplete, Span(text.length, text.length))
            "foo" in text -> ParseError(Reason.UnknownWord, Span(text.indexOf("foo"), text.indexOf("foo") + 3))
            else -> null
        }
        val response = if (error != null) {
            Response.NotUnderstood(error)
        } else {
            Response.Answered(
                ParsedLine(text, emptyList()),
                emptyList(),
                listOf(quantity(text, "km")),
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
    fun `an unfinished query keeps the last answer and shows no error`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.onTextChange("1 +")
        advanceTimeBy(10 * PAUSE_MILLIS)
        assertEquals("1", model.state.value.result?.text)
        assertNull(model.state.value.problem)
    }

    @Test
    fun `an error waits for a pause or for Done, wherever it is`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1 foo")
        assertNull(model.state.value.problem)
        advanceTimeBy(PAUSE_MILLIS + 1)
        assertEquals(Problem("1 foo", Span(2, 5), Problem.Kind.UnknownWord), model.state.value.problem)
        model.onTextChange("1 foo 2")
        assertNull(model.state.value.problem)
        advanceTimeBy(PAUSE_MILLIS + 1)
        assertEquals("1 foo 2", model.state.value.problem?.text)
        model.onTextChange("2 foo")
        assertNull(model.state.value.problem)
        model.onDone()
        assertEquals("2 foo", model.state.value.problem?.text)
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
        val restored = SavedStateHandle(mapOf("picks" to saved.get<Array<String>>("picks")))
        model(restored, file = "restored").onTextChange("8 oz in")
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
        model.remember()
        val entry = model.state.first { it.history.isNotEmpty() }.history.single()
        assertEquals(HistoryEntry(" 8 oz", " 8 oz  km", listOf(pick)), entry)
    }

    @Test
    fun `only an answered query enters the history`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.onTextChange("1 +")
        model.remember()
        assertEquals(0, model.state.value.history.size)
        model.onTextChange("1 ")
        model.remember()
        model.state.first { it.history.isNotEmpty() }
        assertEquals(listOf("1"), model.state.value.history.map { it.text })
    }
}
