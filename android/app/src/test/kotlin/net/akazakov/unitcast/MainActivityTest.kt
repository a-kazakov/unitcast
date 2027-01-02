package net.akazakov.unitcast

import android.content.Context
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.core.graphics.Insets
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.lifecycle.Lifecycle
import androidx.work.WorkManager
import androidx.work.testing.WorkManagerTestInitHelper
import net.akazakov.unitcast.data.RatesWorker
import net.akazakov.unitcast.ui.ShownText
import net.akazakov.unitcast.ui.Tags
import net.akazakov.unitcast.ui.openPage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadow.api.Shadow
import org.robolectric.shadows.ShadowViewRootImpl

private const val TIMEOUT_MILLIS = 20_000L

/** The wiring: the real activity and view model with a prepared calculator. */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
class MainActivityTest {
    /** The tests must not start real background work. */
    @get:Rule(order = 0)
    val work = object : ExternalResource() {
        override fun before() = WorkManagerTestInitHelper.initializeTestWorkManager(RuntimeEnvironment.getApplication())
    }

    @get:Rule(order = 1)
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `the app opens ready to type, answers, and keeps the query when it is recreated`() {
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue(shadowOf(keyboard).isSoftInputVisible)

        rule.onNodeWithTag(Tags.FIELD).performTextInput("8 oz")
        rule.waitUntilAtLeastOneExists(hasText("8 ounces"), TIMEOUT_MILLIS)
        rule.onNodeWithTag(Tags.ANSWER).assertTextContains("≈226.8 g")

        // An unfinished word changes nothing.
        rule.onNodeWithTag(Tags.FIELD).performTextInput(" in lit")
        rule.waitForIdle()
        rule.onNodeWithTag(Tags.ANSWER).assertTextContains("≈226.8 g")
        rule.onNodeWithTag(Tags.FIELD).performTextInput("ers")
        rule.waitUntilAtLeastOneExists(hasText("≈0.24 L"), TIMEOUT_MILLIS)

        rule.activityRule.scenario.recreate()
        rule.waitUntilAtLeastOneExists(hasText("≈0.24 L"), TIMEOUT_MILLIS)
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
    }

    @Test
    @Config(qualifiers = "de-rDE")
    fun `the app speaks the language of the system, also after a change, but the queries keep theirs`() {
        rule.onNodeWithTag(Tags.FIELD).performTextInput("20 Meilen in km")
        rule.waitUntilAtLeastOneExists(hasText("20 Meilen → Kilometer"), TIMEOUT_MILLIS)

        RuntimeEnvironment.setQualifiers("+ar-rEG-ldrtl")
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag(Tags.FIELD).performTextReplacement("30 Meilen in km")
        rule.waitUntilAtLeastOneExists(hasText(ShownText("30 ميلاً ← كيلومتر").text), TIMEOUT_MILLIS)
    }

    @Test
    fun `the app schedules the background work`() {
        val manager = WorkManager.getInstance(rule.activity)
        rule.waitUntil(TIMEOUT_MILLIS) {
            rule.waitForIdle()
            manager.getWorkInfosForUniqueWork(RatesWorker.NAME).get().size == 1
        }
    }

    @Test
    fun `a closed keyboard stays closed`() {
        rule.waitForIdle()
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(rule.activity.window.decorView.windowToken, 0)
        assertFalse(shadowOf(keyboard).isSoftInputVisible)
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
        assertFalse(shadowOf(keyboard).isSoftInputVisible)
    }

    @Test
    fun `a closed keyboard stays closed without a pause, and opens when the user comes back`() {
        rule.waitForIdle()
        val window = rule.activity.window.decorView
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        keyboard.hideSoftInputFromWindow(window.windowToken, 0)
        // A window that turns loses the focus for a moment.
        val root = Shadow.extract<ShadowViewRootImpl>(window.parent)
        listOf(false, true).forEach { hasFocus ->
            rule.runOnUiThread { root.callWindowFocusChanged(hasFocus) }
            rule.waitForIdle()
        }
        assertFalse(shadowOf(keyboard).isSoftInputVisible)

        rule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        rule.waitForIdle()
        assertTrue(shadowOf(keyboard).isSoftInputVisible)
    }

    @Test
    fun `a tap on an example answers it, and the keyboard stays open`() {
        rule.waitUntilAtLeastOneExists(hasText("2 m in ft"), TIMEOUT_MILLIS)
        rule.onNodeWithText("2 m in ft").performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag(Tags.ANSWER).and(hasText("≈6.56 ft")), TIMEOUT_MILLIS)
        rule.onNodeWithTag(Tags.FIELD).assertTextContains("2 m in ft").assertIsFocused()
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue(shadowOf(keyboard).isSoftInputVisible)
    }

    @Test
    @Config(qualifiers = "en-rCA")
    fun `the currency of the country of the phone is the first answer`() {
        rule.onNodeWithTag(Tags.FIELD).performTextInput("100 eur")
        rule.waitUntilAtLeastOneExists(
            hasTestTag(Tags.ANSWER).and(hasText("CAD", substring = true)),
            TIMEOUT_MILLIS,
        )
    }

    @Test
    fun `an amount of money is converted with two taps`() {
        val data = (rule.activity.application as UnitcastApplication).services.userData
        listOf("INR", "INR", "USD").forEach { data.count(setOf(it)) }
        rule.waitUntilAtLeastOneExists(hasText("INR"), TIMEOUT_MILLIS)

        rule.onNodeWithTag(Tags.FIELD).performTextInput("50")
        rule.waitUntilAtLeastOneExists(hasTestTag(Tags.PARSED).and(hasText("50")), TIMEOUT_MILLIS)
        rule.onNode(hasTestTag(Tags.UNIT).and(hasText("INR"))).performClick()
        rule.waitUntilAtLeastOneExists(hasTestTag(Tags.PARSED).and(hasText("50 INR")), TIMEOUT_MILLIS)
        rule.onNode(hasTestTag(Tags.UNIT).and(hasText("INR"))).assertDoesNotExist()
        rule.onNode(hasTestTag(Tags.UNIT).and(hasText("USD"))).performClick()
        rule.onNodeWithTag(Tags.FIELD).assertTextContains("50 INR USD")
        rule.waitUntilAtLeastOneExists(hasTestTag(Tags.PARSED).and(hasText("50 INR → USD")), TIMEOUT_MILLIS)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun `the units are above the keyboard of a phone`() {
        rule.waitUntilAtLeastOneExists(hasTestTag(Tags.UNIT), TIMEOUT_MILLIS)
        listOf("", "8 oz").forEach { text ->
            rule.onNodeWithTag(Tags.FIELD).performTextInput(text)
            listOf(300, 340).forEach { keyboard ->
                openKeyboard(keyboard)
                val row = rule.onNodeWithTag(Tags.KEYS).assertIsDisplayed().fetchSemanticsNode().boundsInWindow
                assertEquals(915f - keyboard, row.bottom, 5f)
                val unit = rule.onAllNodesWithTag(Tags.UNIT).onFirst().assertIsDisplayed()
                assertTrue(unit.fetchSemanticsNode().boundsInWindow.bottom <= row.bottom)
            }
        }
    }

    @Test
    fun `times follow the clock of the device when the app is visible again`() {
        setClock("12")
        rule.onNodeWithTag(Tags.FIELD).performTextInput("6 pm UTC in UTC")
        rule.waitUntilAtLeastOneExists(
            hasTestTag(Tags.PARSED).and(hasText(ShownText("6:00 pm").text, substring = true)),
            TIMEOUT_MILLIS,
        )

        listOf("24" to "18:00 UTC", "12" to "6:00 pm UTC").forEach { (clock, time) ->
            val shown = hasText(ShownText(time).text, substring = true)
            rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED)
            setClock(clock)
            rule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
            listOf(Tags.PARSED, Tags.ANSWER).forEach { tag ->
                rule.waitUntilAtLeastOneExists(hasTestTag(tag).and(shown), TIMEOUT_MILLIS)
            }
        }
    }

    @Test
    fun `the settings show the languages, the date of the rates and the version`() {
        rule.openPage(R.string.settings)
        rule.waitUntilAtLeastOneExists(hasTestTag(Tags.LANGUAGE).and(hasText("English")), TIMEOUT_MILLIS)
        val services = (rule.activity.application as UnitcastApplication).services
        val year = "${services.rates.current().date.year}"
        rule.onNode(hasText("Exchange rates").and(hasText(year, substring = true))).assertExists()
        val version = rule.activity.packageManager.getPackageInfo(rule.activity.packageName, 0).versionName.orEmpty()
        rule.onNode(hasText("Version").and(hasText(version))).assertExists()
    }

    /** Android makes the activity anew when a foldable phone opens. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-port")
    fun `the keyboard stays with the open menu, and a wider window has two buttons and the same query`() {
        rule.onNodeWithTag(Tags.FIELD).performTextInput("5 km")
        rule.onNodeWithContentDescription("More options").performClick()
        rule.onAllNodesWithTag(Tags.PAGE).assertCountEquals(2)
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue(shadowOf(keyboard).isSoftInputVisible)

        RuntimeEnvironment.setQualifiers("w841dp-h701dp-land")
        rule.activityRule.scenario.recreate()
        rule.onNodeWithTag(Tags.PAGE).assertDoesNotExist()
        rule.onNodeWithContentDescription("More options").assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("5 km").assertIsFocused()
        rule.onNodeWithContentDescription("History").assertExists()
        rule.onNodeWithContentDescription("Settings").performClick()
        rule.onNodeWithTag(Tags.SETTINGS_SCREEN).assertExists()
    }

    @Test
    fun `another language takes effect at once`() {
        val languages = (rule.activity.application as UnitcastApplication).services.languages
        val parsed = hasTestTag(Tags.PARSED).and(hasText("5 kilometers"))
        languages.choose(listOf("en"))
        rule.onNodeWithTag(Tags.FIELD).performTextInput("5 キロ")
        rule.waitForIdle()
        rule.onNode(parsed).assertDoesNotExist()
        languages.choose(listOf("en", "ja"))
        rule.waitUntilAtLeastOneExists(parsed, TIMEOUT_MILLIS)
    }

    private fun setClock(hours: String) {
        Settings.System.putString(rule.activity.contentResolver, Settings.System.TIME_12_24, hours)
    }

    /** Tells the window about a keyboard of this [height], as the system does. */
    private fun openKeyboard(height: Int) {
        val insets = WindowInsetsCompat.Builder()
            .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, 24, 0, 0))
            .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, 24))
            .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, height))
            .setVisible(WindowInsetsCompat.Type.ime(), true)
            .build()
        rule.runOnUiThread { ViewCompat.dispatchApplyWindowInsets(rule.activity.window.decorView, insets) }
        rule.waitForIdle()
    }

    @Test
    fun `another reading of a word changes the answer and survives a restart`() {
        rule.onNodeWithTag(Tags.FIELD).performTextInput("8 oz")
        rule.waitUntilAtLeastOneExists(hasText("8 ounces"), TIMEOUT_MILLIS)

        rule.onAllNodesWithTag(Tags.WORD).onFirst().performClick()
        val keyboard = rule.activity.getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
        assertTrue("the menu closes the keyboard", shadowOf(keyboard).isSoftInputVisible)
        // Not a touch: under load, the window of a menu does not always take one here.
        rule.onNodeWithText("US fluid ounces").performSemanticsAction(SemanticsActions.OnClick)
        rule.waitUntilAtLeastOneExists(hasText("8 US fluid ounces"), TIMEOUT_MILLIS)

        rule.activityRule.scenario.recreate()
        rule.waitUntilAtLeastOneExists(hasText("8 US fluid ounces"), TIMEOUT_MILLIS)
    }
}
