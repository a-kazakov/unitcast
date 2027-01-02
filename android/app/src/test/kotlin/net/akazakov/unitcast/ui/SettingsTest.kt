package net.akazakov.unitcast.ui

import androidx.activity.ComponentActivity
import androidx.compose.animation.core.tween
import androidx.compose.runtime.MonotonicFrameClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyDescendant
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.yield
import net.akazakov.unitcast.R
import net.akazakov.unitcast.model.Attempt
import net.akazakov.unitcast.model.LocalModel.Status
import net.akazakov.unitcast.model.Refusal
import net.akazakov.unitcast.rates.RefreshResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowToast
import java.util.Locale
import kotlin.time.Duration.Companion.milliseconds

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-mdpi")
class SettingsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val screen = ScreenRobot(rule)
    private val chosen = mutableListOf<List<String>>()

    private fun open(vararg languages: String) {
        val actions = ScreenActions(
            onLanguagesChange = {
                chosen += it
                screen.settings = screen.settings.copy(languages = it)
            },
        )
        screen.settings = screen.settings.copy(languages = languages.asList())
        screen.show(null, actions = actions)
        rule.openPage(R.string.settings)
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    private fun action(name: String, label: String): (() -> Boolean)? =
        rule.onNodeWithText(name).fetchSemanticsNode().config
            .getOrElseNullable(SemanticsActions.CustomActions) { null }?.find { it.label == label }?.action

    @Test
    fun `the settings open from an empty field, and back closes them`() {
        screen.show(ounces)
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onNodeWithContentDescription("Clear").assertDoesNotExist()
        rule.openPage(R.string.settings)
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
        rule.onNodeWithText("December 29, 2026", useUnmergedTree = true).assertExists()
        rule.onNodeWithTag(Tags.FIELD).assertDoesNotExist()
        back()
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
    }

    @Test
    fun `a language is found without its accents and goes to the end`() {
        open("en", "ja")
        rule.onNodeWithText("Add language").performClick()
        rule.onNodeWithTag(Tags.SEARCH).assertIsFocused().performTextInput("espan")
        rule.onAllNodesWithTag(Tags.LANGUAGE).assertCountEquals(1)
        rule.onNodeWithText("Español").performClick()
        assertEquals(listOf(listOf("en", "ja", "es")), chosen)
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
        rule.onNodeWithText("Español").assertExists()
    }

    @Test
    fun `back leads from the list of all languages to the settings`() {
        open("en")
        rule.onNodeWithText("Add language").performClick()
        rule.onNodeWithTag(Tags.SEARCH).performTextInput("xyz")
        rule.onNodeWithText("No such language").assertExists()
        back()
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
        rule.onNodeWithTag(Tags.SEARCH).assertDoesNotExist()
        assertTrue(chosen.isEmpty())
    }

    @Test
    fun `the page about the app names its sources and opens their pages`() {
        open("en")
        rule.onNodeWithText("About").performClick()
        rule.onNodeWithText("One-Line Unit Converter").assertExists()
        rule.onNodeWithText("GeoNames, CC BY 4.0").assertExists()
        rule.onNodeWithText("Privacy policy").performClick()
        val opened = shadowOf(rule.activity).nextStartedActivity
        assertEquals("https://github.com/a-kazakov/unitcast/blob/main/PRIVACY.md", opened.dataString)
        back()
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
    }

    @Test
    fun `the row about a crash is there only with one, and opens its report`() {
        open("en")
        rule.onNodeWithText("Crash report").assertDoesNotExist()
        screen.settings = screen.settings.copy(crashTime = crashTime)
        rule.onNodeWithText("December 29 at 2:05", substring = true, useUnmergedTree = true).assertExists()
        rule.onNodeWithText("Crash report").performClick()
        rule.onNodeWithTag(Tags.CRASH_SCREEN).assertExists()
        rule.onNodeWithText("Share report").assertExists()
        // Without a query there is nothing to choose.
        rule.onAllNodes(isToggleable()).assertCountEquals(0)
        back()
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
    }

    @Test
    fun `the button at the exchange rates asks for an update`() {
        var taps = 0
        screen.show(null, actions = ScreenActions(onUpdateRates = { taps++ }))
        rule.openPage(R.string.settings)
        rule.onNodeWithContentDescription("Update exchange rates").performClick()
        assertEquals(1, taps)
        screen.settings = screen.settings.copy(isUpdatingRates = true)
        rule.onNodeWithContentDescription("Update exchange rates").assertIsNotEnabled()
    }

    @Test
    fun `one line says whether the device has a model, and switches it off`() {
        val uses = mutableListOf<Boolean>()
        var downloads = 0
        val actions = ScreenActions(
            onUseModel = {
                uses += it
                screen.settings = screen.settings.copy(usesModel = it)
            },
            onDownloadModel = { downloads++ },
        )
        screen.show(null, actions = actions)
        rule.openPage(R.string.settings)
        val row = rule.onNodeWithTag(Tags.MODEL)
        mapOf(
            Status.Unavailable to "Not available on this device",
            Status.Downloading to "Downloading",
            Status.Failed("java.lang.NullPointerException") to "Could not be started: java.lang.NullPointerException",
            Status.Downloadable to "Not downloaded",
        ).forEach { (status, text) ->
            screen.settings = screen.settings.copy(model = status)
            row.assertTextContains(text)
        }
        row.performClick()
        assertEquals(1, downloads)
        screen.settings = screen.settings.copy(model = Status.Available)
        row.assertTextContains("Available").assertIsOn().performClick().assertIsOff().performClick().assertIsOn()
        assertEquals(listOf(false, true), uses)
    }

    @Test
    fun `a long press on the line of the model shows why it did not help`() {
        open("en")
        val attempts = listOf(
            Attempt("how high is it", "REFUSE", Refusal.ByModel, "", 800.milliseconds),
            Attempt("half past", "5:30", Refusal.ForeignNumber, "5:30", 900.milliseconds),
            Attempt("a pound", "1 lb", null, "", 700.milliseconds),
        )
        listOf(
            Status.Available,
            Status.Downloadable,
            Status.Downloading,
            Status.Unavailable,
            Status.Failed("GenAiException 4"),
        ).forEach { status ->
            screen.settings = screen.settings.copy(model = status, attempts = attempts)
            rule.onNodeWithTag(Tags.MODEL).performTouchInput { longClick() }
            rule.onNodeWithTag(Tags.ATTEMPTS_SCREEN).assertExists()
            rule.onNodeWithText("model refused · 800 ms").assertExists()
            rule.onNodeWithText("foreign number · 5:30 · 900 ms").assertExists()
            rule.onNodeWithText("answered · 700 ms").assertExists()
            back()
            // TalkBack has no long press of its own.
            val action = rule.onNodeWithTag(Tags.MODEL).fetchSemanticsNode().config[SemanticsActions.OnLongClick]
            assertEquals("Show what became of the latest phrases", action.label)
            rule.onNodeWithTag(Tags.MODEL).performSemanticsAction(SemanticsActions.OnLongClick)
            rule.onNodeWithTag(Tags.ATTEMPTS_SCREEN).assertExists()
            back()
            rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
        }
    }

    @Test
    fun `a message says what the update of the rates has done`() {
        var update by mutableStateOf<RefreshResult?>(null)
        rule.setContent { UpdateMessage(update) { update = null } }
        mapOf(
            RefreshResult.Updated to "Exchange rates updated",
            RefreshResult.Fresh to "The exchange rates have not changed",
            RefreshResult.Offline to "The exchange rates could not be updated",
        ).forEach { (result, message) ->
            update = result
            rule.waitForIdle()
            assertEquals(message, ShadowToast.getTextOfLatestToast())
            assertEquals(null, update)
        }
    }

    @Test
    fun `without a browser, a link does nothing`() {
        shadowOf(rule.activity.application).checkActivities(true)
        open("en")
        rule.onNodeWithText("About").performClick()
        rule.onNodeWithText("Privacy policy").performClick()
        rule.onNodeWithTag(Tags.ABOUT_SCREEN).assertExists()
    }

    @Test
    fun `all languages but the last one can be removed`() {
        open("en", "es")
        rule.onNodeWithContentDescription("Remove English").performClick()
        assertEquals(listOf(listOf("es")), chosen)
        rule.onNodeWithContentDescription("Remove Español").assertDoesNotExist()
        rule.onNodeWithTag(Tags.HANDLE, useUnmergedTree = true).assertDoesNotExist()
    }

    @Test
    fun `with all languages active, there is none to add`() {
        open("ar", "de", "en", "es", "ja")
        rule.onNodeWithText("Add language").assertDoesNotExist()
    }

    @Test
    fun `a dragged language changes its place, and it is stored once`() {
        open("en", "ja", "de")
        val rows = rule.onAllNodesWithTag(Tags.LANGUAGE).fetchSemanticsNodes().map { it.boundsInRoot.top }
        rule.onAllNodesWithTag(Tags.HANDLE, useUnmergedTree = true)[2].performTouchInput {
            down(center)
            repeat(10) { moveBy(Offset(0f, (rows[0] - rows[2]) / 10)) }
        }
        assertTrue(chosen.isEmpty())
        assertEquals("the row is under the finger", rows[0], rowOf("Deutsch"), 1f)
        rule.onAllNodesWithTag(Tags.HANDLE, useUnmergedTree = true)[0].performTouchInput { up() }
        assertEquals(listOf(listOf("de", "en", "ja")), chosen)
        assertEquals(rows, listOf("Deutsch", "English", "日本語").map(::rowOf))
    }

    @Test
    fun `a language that returns to its place stores nothing`() {
        open("en", "ar")
        rule.onAllNodesWithTag(Tags.HANDLE, useUnmergedTree = true)[0].performTouchInput {
            down(center)
            moveBy(Offset(0f, 10f))
            up()
        }
        rule.waitForIdle()
        assertTrue(chosen.isEmpty())
    }

    @Test
    fun `a new drag stops the animation after the last one`() = runTest {
        val order = LanguageOrder(listOf("en", "ko")) { chosen += it }.apply { step = 100f }
        order.drag("en", 30f)
        withContext(TestFrames()) {
            val settling = launch(start = CoroutineStart.UNDISPATCHED) { order.drop(tween(1_000)) }
            order.drag("ko", -20f)
            settling.join()
        }
        assertEquals("ko" to -20f, order.moving to order.offset)
        order.drag("ko", -60f)
        assertEquals(listOf("ko", "en"), order.languages)
        assertTrue(chosen.isEmpty())
    }

    /** Each frame comes at once, a tenth of a second after the last one. */
    private class TestFrames : MonotonicFrameClock {
        private var time = 0L

        override suspend fun <R> withFrameNanos(onFrame: (Long) -> R): R {
            yield()
            time += 100_000_000
            return onFrame(time)
        }
    }

    private fun rowOf(name: String): Float =
        rule.onNode(hasTestTag(Tags.LANGUAGE).and(hasAnyDescendant(hasText(name))), useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot.top

    @Test
    fun `TalkBack moves a language with actions`() {
        open("en", "de")
        assertEquals(null, action("English", "Move up"))
        rule.runOnUiThread { checkNotNull(action("English", "Move down"))() }
        assertEquals(listOf(listOf("de", "en")), chosen)
        rule.waitForIdle()
        assertEquals(null, action("English", "Move down"))
    }

    @Test
    fun `languages have their own names, and the search knows both names`() {
        assertEquals(listOf("日本語", "Deutsch", "Español"), listOf("ja", "de", "es").map(::ownNameOf))
        val languages = named(listOf("ja", "es", "de"), Locale.ENGLISH)
        assertEquals(listOf("de", "ja", "es"), languages.map { it.code })
        fun search(text: String) = found(languages, text, Locale.ENGLISH).map { it.code }
        assertEquals(listOf("de"), search("germ"))
        assertEquals(listOf("es"), search(" ESPA "))
        assertEquals(listOf("ja"), search("日本"))
        assertEquals(listOf("de", "ja", "es"), search(" "))
        assertEquals(emptyList<String>(), search("deutschx"))
    }
}
