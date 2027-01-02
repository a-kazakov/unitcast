package net.akazakov.unitcast.ui

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.lifecycle.SavedStateHandle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.WordChoice
import net.akazakov.unitcast.data.FakeRates
import net.akazakov.unitcast.data.FakeUsage
import net.akazakov.unitcast.data.UserData
import net.akazakov.unitcast.data.languagesFor
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.Clock
import java.time.Instant
import java.time.ZoneOffset

/** How the user's choices and finished queries affect the next ones, with prepared answers. */
@OptIn(ExperimentalCoroutinesApi::class)
class ReadingsOfUserTest {
    @get:Rule
    val folder = TemporaryFolder()
    private val dispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.userData(): UserData {
        val store = PreferenceDataStoreFactory.create(scope = backgroundScope) {
            folder.root.resolve("user.preferences_pb")
        }
        return UserData(store, backgroundScope, FakeUsage, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC))
    }

    private fun TestScope.sampleModel(data: UserData, vararg languages: String = arrayOf("en")) = UnitcastViewModel(
        { text, picks ->
            val spoken = data.languageScores.first()
            calculated(text, picks, data.favourites.first(), languages = languages.asList(), spoken = spoken)
        },
        { null },
        data,
        FakeRates(),
        languagesFor(data),
        { _, _ -> emptyList() },
        SavedStateHandle(),
    ).also { runCurrent() }

    private fun UnitcastViewModel.answers() = state.value.result?.answers.orEmpty()

    private fun UnitcastViewModel.parsed() = state.value.result?.parsed?.text

    /** Clears the field with its button, types the [text] and returns the parsed line. */
    private fun UnitcastViewModel.ask(text: String): String? {
        record()
        onTextChange("")
        onTextChange(text)
        return parsed()
    }

    /** The parsed line of a [text] that the user does not finish. */
    private fun UnitcastViewModel.parsedAs(text: String): String? {
        onTextChange(text)
        return parsed().also { onTextChange("") }
    }

    /** Chooses the reading of the only ambiguous word that has this [name]. */
    private fun UnitcastViewModel.choose(name: String) {
        val word = checkNotNull(state.value.result).words.single()
        onPick(PickedReading.of(word.span, word.options.single { it.name == name }.reading))
    }

    @Test
    fun `the default reading is the one with the highest score`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)

        assertEquals("20 nanometers", model.ask("20 nm"))
        model.choose("nautical miles")
        assertEquals("20 nautical miles", model.parsed())
        assertEquals("one use is not enough", "20 nanometers", model.ask("20 nm"))
        model.choose("nautical miles")
        assertEquals("two are", "20 nautical miles", model.ask("20 nm"))
        repeat(3) { model.ask("20 nm") }

        model.ask("20 nm")
        model.choose("nanometers")
        assertEquals("20 nanometers", model.parsed())
        assertEquals("one choice does not outweigh many", "20 nautical miles", model.ask("20 nm"))
    }

    @Test
    fun `a choice after Enter replaces the default in the count`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        model.onTextChange("8 oz")
        model.onDone()
        assertEquals(listOf("ounce"), data.favourites.first().keys.toList())
        model.choose("US fluid ounces")
        assertEquals(listOf("fluid-ounce"), data.favourites.first().keys.toList())
    }

    @Test
    fun `a picked place comes first next time, and the history keeps the one that it showed`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        val query = "3 pm Birmingham"
        model.onTextChange(query)
        model.onDone()
        val british = model.state.value.history.single()
        assertEquals("a default does not add a use", emptyMap<String, Double>(), data.favourites.first())

        model.choose("Birmingham, Alabama")
        assertEquals("one choice adds one use", listOf(1.0), data.favourites.first().values.toList())
        assertEquals("December 29, 2026, 1:00 pm Pacific", model.answers().first().text)
        val american = model.state.value.history.first()
        data.count(data.favourites.first().keys)

        model.onTextChange("")
        model.onTextChange(query)
        assertEquals("December 29, 2026, 3:00 pm Birmingham, Alabama", model.parsed())
        model.onTextChange("")
        model.onOpen(british)
        model.onTextChange(query)
        assertEquals("December 30, 2026, 3:00 pm Birmingham, United Kingdom", model.parsed())
        model.onOpen(american)
        model.onTextChange(query)
        assertEquals("December 29, 2026, 3:00 pm Birmingham, Alabama", model.parsed())
    }

    @Test
    fun `a copied line of a target comes first the next time, and the history keeps its order`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data)
        val query = "now in Portland"
        fun places() = model.answers().map { it.text.substringAfterLast("m ") }
        assertEquals("December 29, 2026, 9:36 pm Pacific → Portland", model.ask(query))
        assertEquals(emptyList<WordChoice>(), model.state.value.result?.words)
        model.onDone()
        val entry = model.state.value.history.single()
        repeat(2) {
            model.onCopy(model.answers()[1])
            assertEquals(listOf("Portland, Oregon", "Portland, Maine"), places())
            model.ask(query)
        }
        assertEquals(listOf("Portland, Maine", "Portland, Oregon"), places())
        model.onTextChange("")
        model.onOpen(entry)
        model.onTextChange(query)
        assertEquals(listOf("Portland, Oregon", "Portland, Maine"), places())
    }

    /** `mil` is a million in English and a thousand in Spanish. */
    @Test
    fun `a choice for a word of two languages stays in the history, and decides the next time`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data, "en", "es")
        assertEquals("5,000,000 USD", model.ask("5 mil USD"))
        model.choose("5000")
        assertEquals("5000 USD", model.parsed())
        model.onDone()
        val spanish = model.state.value.history.single()
        assertEquals("another number", "7000 USD", model.ask("7 mil USD"))
        assertEquals("5000 USD", model.ask("5 mil USD"))
        model.choose("5,000,000")
        model.onDone()
        val english = model.state.value.history.first()
        assertEquals(listOf("5 mil USD", "7 mil USD", "5 mil USD"), model.state.value.history.map { it.text })
        listOf(spanish to "5000 USD", english to "5,000,000 USD", spanish to "5000 USD").forEach { (entry, line) ->
            model.onTextChange("")
            model.onOpen(entry)
            model.onTextChange(entry.text)
            assertEquals(line, model.parsed())
            model.onDone()
        }
    }

    /** `ct` is a euro cent in German and a carat in Spanish. */
    @Test
    fun `the languages of the finished queries decide on a word of two languages`() = runTest(dispatcher) {
        val data = userData()
        val model = sampleModel(data, "es", "de")
        assertEquals("the order of the settings", "5 carats", model.parsedAs("5 ct"))
        listOf("20 Minuten", "20 minutos", "30 Minuten", "40 Minuten", "50 Minuten", "").forEach { model.ask(it) }
        assertEquals(listOf("de", "es"), data.languageScores.first().keys.toList())
        assertEquals("the languages", "5 euro cents", model.parsedAs("5 ct"))
        assertEquals("the query itself", "5 carats + 30 grams", model.parsedAs("5 ct + 30 g"))
        repeat(2) { data.count(setOf("carat")) }
        assertEquals("the unit", "5 carats", model.parsedAs("5 ct"))
    }
}
