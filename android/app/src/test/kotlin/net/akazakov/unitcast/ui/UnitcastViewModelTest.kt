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
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.calculation.ParsedLine
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.Response
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.data.ExampleSource
import net.akazakov.unitcast.data.FakeRates
import net.akazakov.unitcast.data.FakeUsage
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.data.Languages
import net.akazakov.unitcast.data.Rates
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.data.languagesFor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset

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
        return UserData(store, backgroundScope, FakeUsage, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
    }

    private fun TestScope.model(
        saved: SavedStateHandle = SavedStateHandle(),
        data: UserData = userData(),
        rates: Rates = FakeRates(),
        languages: Languages = languagesFor(data),
        examples: ExampleSource = ExampleSource { _, _ -> emptyList() },
    ) = UnitcastViewModel(::answer, { null }, data, rates, languages, examples, saved)

    /** What a new process gets. */
    private fun SavedStateHandle.copy() = SavedStateHandle(keys().associateWith { get<Any?>(it) })

    private fun UnitcastViewModel.texts() = state.value.history.map { it.text }

    private suspend fun answer(text: String, picks: List<PickedReading>): Calculation {
        asked += text to picks
        if (text == "slow") slow.await()
        val error = when {
            text == "fault" -> Response.Failure("internal", Span(0, 5))
            text.trimEnd().endsWith("+") -> Response.Failure("incomplete", Span(text.length, text.length))
            "foo" in text -> Response.Failure("unknown_word", Span(text.indexOf("foo"), text.indexOf("foo") + 3))
            else -> null
        }
        val response = if (error != null) {
            error
        } else {
            Response.Answered(
                ParsedLine(text, emptyList()),
                emptyList(),
                listOf(quantity(if (text == "now") clock else text, "km")),
                usesRates = false,
                units = emptyList(),
                languages = emptySet(),
                readings = emptyList(),
                hasManyTargets = false,
            )
        }
        val today = LocalDate.of(2026, 12, 29)
        return Calculation(response, today, today, units = null)
    }

    /** With the prepared answers for the units that the user prefers. */
    private fun TestScope.sampleModel(data: UserData, saved: SavedStateHandle = SavedStateHandle()) = UnitcastViewModel(
        { text, picks -> calculated(text, picks, data.favourites.first()) },
        { null },
        data,
        FakeRates(),
        languagesFor(data),
        { _, _ -> emptyList() },
        saved,
    ).also { runCurrent() }

    /** Types all of [text] letter by letter into an empty field, with a long pause after each one. */
    private fun TestScope.type(model: UnitcastViewModel, text: String) {
        model.onTextChange("")
        text.indices.forEach {
            model.onTextChange(text.take(it + 1))
            advanceTimeBy(2 * RECORD_MILLIS)
        }
    }

    private fun UnitcastViewModel.answers() = state.value.result?.answers.orEmpty()

    private fun UnitcastViewModel.answerIn(unit: String) = state.value.result?.answers?.single { it.key == unit }?.text

    private fun UnitcastViewModel.parsed() = state.value.result?.parsed?.text

    /** Chooses the reading of the only ambiguous word that has this [name]. */
    private fun UnitcastViewModel.choose(name: String) {
        val word = checkNotNull(state.value.result).words.single()
        onPick(PickedReading.of(word.span, word.options.single { it.name == name }.reading))
    }

    @Test
    fun `half of an emoji does not reach the library, which would throw`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("")
        model.onTextChange("5 km \uD83D")
        assertEquals("5 km ?", asked.last().first)
    }

    @Test
    fun `a query counts each of its units once, when it is finished`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        type(model, "5 lb + 5 lb in kg")
        assertEquals("a pause does not count", emptyList<String>(), data.favourites.first().keys.toList())
        model.onDone()
        assertEquals(setOf("pound", "kilogram"), data.favourites.first().keys)
        repeat(3) { model.onDone() }
        repeat(3) { model.onStop() }
        // Two uses are more than one, however often the user pressed Enter.
        listOf("1 mi", "2 miles", "").forEach {
            model.onTextChange("")
            model.onTextChange(it)
            model.onStop()
        }
        assertEquals("mile", data.favourites.first().keys.first())
    }

    @Test
    fun `a query that goes on after a stop counts its last version`() = runTest(dispatcher) {
        val data = userData()
        val saved = SavedStateHandle()
        val model = sampleModel(data, saved)
        model.onTextChange("5 km")
        model.onStop()
        assertEquals(listOf("kilometer"), data.favourites.first().keys.toList())
        val restored = sampleModel(data, saved.copy())
        restored.onTextChange("5 km")
        restored.onTextChange("5 kg")
        restored.onStop()
        assertEquals(listOf("kilogram"), data.favourites.first().keys.toList())
    }

    @Test
    fun `clearing the field and a copy count too`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        model.onTextChange("5 km")
        model.onCopy(checkNotNull(model.state.value.result).answers.single { it.key == "foot" })
        // The clear button.
        model.record()
        model.onTextChange("")
        assertEquals(setOf("kilometer", "foot"), data.favourites.first().keys)
        assertEquals("the row is up to date", listOf("USD", "km", "EUR", "ft"), model.units().take(4))
    }

    @Test
    fun `an example is answered at once, but neither counted nor recorded`() = runTest(dispatcher) {
        val data = userData()
        val saved = SavedStateHandle()
        val model = sampleModel(data, saved)
        model.tapExample()
        assertEquals("1 pound → kilograms", model.parsed())
        advanceTimeBy(2 * RECORD_MILLIS)
        model.onDone()
        model.record()
        model.onStop()
        val restored = sampleModel(data, saved.copy())
        restored.onTextChange("1 lb in kg")
        advanceTimeBy(2 * RECORD_MILLIS)
        restored.onTextChange("")
        restored.onStop()
        assertEquals(emptyList<String>(), restored.texts())
        assertEquals(emptyMap<String, Double>(), data.favourites.first())
    }

    @Test
    fun `an example that the user changes is a query like any other`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        model.tapExample()
        model.onTextChange("1 lb in g")
        advanceTimeBy(2 * RECORD_MILLIS)
        model.onStop()
        assertEquals(listOf("1 lb in g"), model.texts())
        assertEquals(setOf("pound", "gram"), data.favourites.first().keys)
    }

    @Test
    fun `an example counts when its answer is copied`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        model.tapExample()
        model.onCopy(checkNotNull(model.state.value.result).answers.first())
        model.onStop()
        assertEquals(listOf("1 lb in kg"), model.texts())
        assertEquals(setOf("pound", "kilogram"), data.favourites.first().keys)
    }

    /** As the screen does. */
    @Test
    fun `the examples stay until the app starts anew`() = runTest(dispatcher) {
        val numbers = mutableListOf<Int>()
        val source = ExampleSource { _, number ->
            numbers += number
            listOf(Example(1, "$number"))
        }
        val data = userData()
        val languages = languagesFor(data).apply { setUp() }
        val saved = SavedStateHandle()
        val model = model(saved, data, languages = languages, examples = source)
        runCurrent()
        val first = model.state.value.examples
        assertEquals(listOf(Example(1, "${numbers.first()}")), first)
        model.onTextChange("1 lb in kg")
        model.onTextChange("")
        model.onStop()
        model.onStart()
        runCurrent()
        assertEquals(first, model.state.value.examples)

        // Android has ended the process in between.
        val restored = model(saved.copy(), data, languages = languages, examples = source)
        runCurrent()
        assertEquals(first, restored.state.value.examples)
        assertEquals(1, numbers.distinct().size)

        model(SavedStateHandle(), data, languages = languages, examples = source)
        runCurrent()
        assertEquals(2, numbers.distinct().size)
    }

    /** The language of the app in this test is English. */
    @Test
    fun `the examples are in the first language of the queries`() = runTest(dispatcher) {
        val drawn = mutableListOf<String>()
        val source = ExampleSource { language, _ ->
            drawn += language
            listOf(Example(1, language))
        }
        val data = userData()
        val languages = languagesFor(data)
        val model = model(data = data, languages = languages, examples = source)
        runCurrent()
        assertNull(model.state.value.examples)
        assertEquals("nothing is drawn that may change", emptyList<String>(), drawn)
        languages.choose(listOf("ru", "en"))
        runCurrent()
        assertEquals(listOf(Example(1, "ru")), model.state.value.examples)
        // The user changes the order in the settings and comes back.
        languages.choose(listOf("en", "ru"))
        runCurrent()
        assertEquals(listOf(Example(1, "en")), model.state.value.examples)
        assertEquals(listOf("ru", "en"), drawn.distinct())
    }

    private fun UnitcastViewModel.tapExample() {
        onTextChange("")
        onOpen(HistoryEntry("1 lb in kg", answer = ""), isExample = true)
        onTextChange("1 lb in kg")
    }

    private fun UnitcastViewModel.units() = state.value.units.orEmpty().map { it.text }

    @Test
    fun `an entry of the history keeps its reading when the preferences change`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        model.onTextChange("8 oz")
        model.onDone()
        val entry = model.state.value.history.single()
        repeat(3) { data.count(setOf("fluid-ounce")) }
        model.onTextChange("")
        model.onTextChange("8 oz")
        assertEquals("8 US fluid ounces", model.parsed())
        model.onOpen(entry)
        model.onTextChange("8 oz")
        assertEquals("8 oz avdp", model.parsed())
    }

    @Test
    fun `a copied duration in several units is a use of each of them`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        model.onTextChange("800 s")
        model.onCopy(model.answers().single { it.text == "13 min 20 s" })
        model.onStop()
        val set = "week+day+hour+minute+second"
        assertEquals(setOf("minute", "second", set), data.favourites.first().keys)
    }

    @Test
    fun `a charge is in coulombs whatever the user has used`() = runTest(dispatcher) {
        val everyday = listOf("USD", "CAD", "kilometer", "celsius", "second", "ampere", "ampere*second")
        for (used in listOf(emptyList(), everyday)) {
            val data = userData("used ${used.size}")
            used.forEach { data.count(setOf(it)) }
            val model = sampleModel(data)
            model.onTextChange("1s * 3a")
            assertEquals("3 C", model.answers().first().text)
            assertEquals(null, model.answers().find { it.key == "ampere*second" })
        }
    }

    @Test
    fun `an entry of the history gets the reading that its changes ask for`() = runTest(dispatcher) {
        val model = sampleModel(userData())
        model.onTextChange("8 oz")
        model.onDone()
        model.onOpen(model.state.value.history.single())
        model.onTextChange("8 oz in liters")
        assertEquals("8 US fluid ounces → liters", model.parsed())
    }

    @Test
    fun `an entry of the history keeps the reading that it shows when a unit is added`() = runTest(dispatcher) {
        val cases = listOf(Triple("500 cal", "kilocalorie", "kilojoule"), Triple("¥100", "CNY", "USD"))
        cases.forEach { (text, liked, to) ->
            val data = userData(text)
            val model = sampleModel(data)
            model.onTextChange(text)
            model.onDone()
            val shown = model.answerIn(to)
            val entry = model.state.value.history.single()
            repeat(3) { data.count(setOf(liked)) }
            model.onOpen(entry)
            model.onTextChange(entry.text)
            assertEquals("the entry means what it meant", shown, model.answerIn(to))
            val unit = checkNotNull(model.state.value.units).first { it.key == to }

            // A tap adds the unit at once, and a finger types it letter by letter.
            listOf("$text ${unit.text}", "$text i", "$text in ${unit.text}").forEach(model::onTextChange)
            assertEquals(1, model.state.value.result?.answers?.size)
            assertEquals(shown, model.answerIn(to))
            model.onOpen(entry)
            model.onTextChange(entry.text)
            model.onTextChange("$text ${unit.text}")
            assertEquals(1, model.state.value.result?.answers?.size)
            assertEquals(shown, model.answerIn(to))
        }
    }

    @Test
    fun `a unit without a numerator breaks no later query`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        listOf("5 per day", "(20 EUR + 10 USD)/mo").forEach {
            model.onTextChange(it)
            model.onDone()
        }
        assertTrue("/day" in data.favourites.first())
        model.onTextChange("5 km")
        assertEquals("5 kilometers", model.parsed())
    }

    @Test
    fun `a frequent unit leads the answers`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        model.onTextChange("20 USD")
        assertFalse(checkNotNull(model.state.value.result).answers.any { it.key == "CAD" })
        // The first currency of the data starts with 3.
        listOf("50 CAD", "60 CAD", "70 CAD", "80 CAD").forEach { type(model, it) }
        model.onTextChange("")
        model.onTextChange("20 USD")
        assertEquals("28.73 CAD", model.state.value.result?.answers?.first()?.text)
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
    fun `an unfinished query keeps the last answer and is dimmed at once`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        listOf("1 +", "1 foo").forEach { text ->
            model.onTextChange(text)
            assertTrue(model.state.value.isStale)
            assertEquals("1", model.state.value.result?.text)
            advanceTimeBy(100 * RECORD_MILLIS)
            assertNull(model.state.value.problem)
            model.onTextChange("1")
            assertFalse(model.state.value.isStale)
        }
    }

    @Test
    fun `an internal failure has its own message without blaming the text`() = runTest(dispatcher) {
        val model = model(SavedStateHandle())
        model.onTextChange("fault")
        assertNull(model.state.value.problem)
        model.onDone()
        assertEquals(Problem("fault", Span(0, 0), Problem.Kind.Internal), model.state.value.problem)
        model.onTextChange("1")
        assertNull(model.state.value.problem)
    }

    @Test
    fun `an error appears on Enter only and stays until the text changes`() = runTest(dispatcher) {
        val saved = SavedStateHandle()
        val model = model(saved)
        val problem = Problem("1 foo", Span(2, 5), Problem.Kind.UnknownWord)
        model.onTextChange("1 foo")
        advanceTimeBy(100 * RECORD_MILLIS)
        assertNull(model.state.value.problem)
        model.onDone()
        assertEquals(problem, model.state.value.problem)

        // The user leaves the app and comes back.
        model.record()
        model.onStart()
        advanceTimeBy(100 * RECORD_MILLIS)
        assertEquals(problem, model.state.value.problem)

        val restored = model(saved.copy(), userData("restored"))
        restored.onStart()
        restored.onTextChange("1 foo")
        assertEquals(problem, restored.state.value.problem)

        model.onTextChange("1 foo 2")
        advanceTimeBy(100 * RECORD_MILLIS)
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
    fun `rates that anything downloads give a new answer`() = runTest(dispatcher) {
        val rates = FakeRates()
        val model = model(rates = rates)
        model.onTextChange("1")
        assertEquals(1, asked.size)
        rates.downloaded.value = rates.current()
        assertEquals(listOf("1", "1"), asked.map { it.first })
    }

    @Test
    fun `another list of languages calculates the answer again`() = runTest(dispatcher) {
        val data = userData()
        val languages = languagesFor(data).apply { setUp() }
        val model = model(data = data, languages = languages)
        model.onTextChange("1")
        languages.choose(listOf("de", "en"))
        assertEquals(listOf("1", "1"), asked.map { it.first })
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
    fun `after an undo the query on the screen goes on in its entry`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("1")
        model.onDone()
        model.onTextChange("2")
        model.record()
        val entries = model.state.value.history
        val undo = model.onClearHistory()
        assertEquals(emptyList<String>(), model.texts())
        undo()
        assertEquals(entries, model.state.value.history)
        model.onTextChange("2 km")
        model.record()
        assertEquals(listOf("2 km", "1"), model.texts())
    }

    @Test
    fun `a cleared history stays empty although the answer changes`() = runTest(dispatcher) {
        val model = model()
        model.onTextChange("now")
        model.record()
        model.onClearHistory()
        clock = "00:01"
        model.onStart()
        advanceTimeBy(2 * RECORD_MILLIS)
        model.onStop()
        assertEquals(emptyList<String>(), model.texts())
        model.onTextChange("now ")
        model.onTextChange("now + 1")
        model.record()
        assertEquals(listOf("now + 1"), model.texts())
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
