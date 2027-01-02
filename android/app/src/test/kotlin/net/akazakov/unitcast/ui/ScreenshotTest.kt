package net.akazakov.unitcast.ui

import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import net.akazakov.unitcast.R
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.model.Attempt
import net.akazakov.unitcast.model.LocalModel
import net.akazakov.unitcast.model.Refusal
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.time.Duration.Companion.milliseconds

private const val PHRASE = "the recipe needs a pound of flour, what is that in kilos"
private const val MANY_WORDS = "(4 m * 5 m + 3 m * 2.5 m) at €14/m²/month"

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class ScreenshotTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    @Test fun small_phone_keyboard() = capture("small_phone_keyboard") { show(francs, 260) }

    @Test fun old_rates() = capture("old_rates") { show(result("100 swiss francs", today.minusDays(9)), 260) }

    @Test fun clock_24_hours() = capture("clock_24_hours") { show(result("6 pm UTC in Tokyo", is24Hour = true), 260) }

    @Test fun small_phone_dark() = capture("small_phone_dark") { show(ounces, 0, dark = true) }

    @Test
    @Config(fontScale = 2f)
    fun small_phone_font_200() = capture("small_phone_font_200") { show(long, 260) }

    @Test fun empty() = capture("empty") { show(null, 260) }

    @Test
    @Config(fontScale = 2f)
    fun empty_font_200() = capture("empty_font_200") { show(null, 260) }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun empty_landscape() = capture("empty_landscape") { show(null, 0) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun empty_tablet() = capture("empty_tablet") { show(null, 380) }

    /** The same number without rounding is below the main answer, in the same space. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun exact_form() = capture("exact_form") { show(rootForm, 340) }

    @Test fun duration() = capture("duration") { show(result("100 MB at 1 Mbps"), 260) }

    @Test fun error() = capture("error") {
        show(ounces, 260)
        field.edit { append(" in litter") }
        state = state.after(outcomeOf("8 oz in litter", calculated("8 oz in litter")))
    }

    @Test fun dimmed() = capture("dimmed") {
        show(ounces, 260)
        state = state.copy(isStale = true)
        field.edit { append(" in li") }
    }

    @Test
    fun readings() = captureWindows("readings") {
        show(ounces, 260)
        openReadings()
    }

    @Test
    @Config(qualifiers = "w360dp-h400dp-mdpi")
    fun readings_split() = captureWindows("readings_split") {
        show(ounces, 230)
        openReadings()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun places() = capture("places") { show(birmingham, 340) }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun places_menu() = captureWindows("places_menu") {
        show(birmingham, 340)
        openReadings()
    }

    /** A target that means several places has an answer for each, and no menu. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun target_places() = capture("target_places") { show(result("now in Portland"), 340) }

    /** A target that means many currencies: the list scrolls. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun target_many() = capture("target_many") { show(result("100 eur in dollars"), 340) }

    /** `mil` is a million in English and a thousand in Spanish. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun languages_number_menu() = captureWindows("languages_number_menu") {
        show(result("5 mil USD", languages = listOf("en", "es")), 340)
        openReadings()
    }

    /** `w` is a week in English and "in" in Polish. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun week_or_polish_in_menu() = captureWindows("week_or_polish_in_menu") {
        show(result("1w2d", languages = listOf("en", "pl")), 340)
        openReadings()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun lengths_menu() = captureWindows("lengths_menu") {
        show(result("20 EUR/mo in EUR/day"), 340)
        openReadings()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun copy_menu() = captureWindows("copy_menu") {
        show(result("12345678 m in miles"), 340)
        longPress(rule.onNodeWithTag(Tags.ANSWER))
        waitForWays(5)
    }

    /** The menu of an answer in the list, from right to left. */
    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_copy_menu() = captureWindows("arabic_copy_menu") {
        showIn("ar", "-5 كم")
        longPress(rule.onAllNodesWithTag(Tags.OPTION).onFirst())
        waitForWays(5)
    }

    /** Each length of the unit in a target is an answer. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun target_lengths() = capture("target_lengths") { show(result("1 year in months"), 340) }

    /** Many ambiguous words, even in denominators and with an exponent. */
    @Test
    fun readings_many() = capture("readings_many") { show(result(MANY_WORDS), 260) }

    @Test
    fun readings_many_dark() = capture("readings_many_dark") { show(result(MANY_WORDS), 260, dark = true) }

    @Test
    @Config(fontScale = 2f)
    fun places_font_200() = capture("places_font_200") { show(result("3 pm Portland in UTC"), 260) }

    /** The on-device model has made the formula. */
    @Test fun interpreted() = capture("interpreted") { showInterpreted() }

    @Test
    @Config(fontScale = 2f)
    fun interpreted_font_200() = capture("interpreted_font_200") { showInterpreted(dark = true) }

    @Test fun asking() = capture("asking") {
        show(ounces, 340)
        state = state.copy(isAsking = true, isStale = true)
        field.setTextAndPlaceCursorAtEnd(PHRASE)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun settings_model() = capture("settings_model") {
        settings = settings.copy(model = LocalModel.Status.Downloadable)
        openSettings()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun attempts() = capture("attempts") {
        val attempts = listOf(
            Attempt(PHRASE, "1 lb → kg", null, "", 850.milliseconds),
            Attempt("the train leaves at half past five", "5:30", Refusal.ForeignNumber, "5:30", 790.milliseconds),
            Attempt("how high is the tower", "REFUSE", Refusal.ByModel, "", 610.milliseconds),
            Attempt("a pound of sugar for the cake in grams", null, Refusal.Failed, "code 4", 32.milliseconds),
        )
        settings = settings.copy(attempts = attempts)
        openSettings()
        rule.onNodeWithTag(Tags.MODEL).performTouchInput { longClick() }
    }

    private fun ScreenRobot.showInterpreted(dark: Boolean = false) {
        show(interpreted, 340, dark)
        field.setTextAndPlaceCursorAtEnd(PHRASE)
    }

    @Test fun history() = capture("history") {
        show(ounces, 0)
        rule.openPage(R.string.history)
    }

    @Test fun history_undo() = capture("history_undo") { showCleared() }

    @Test
    @Config(fontScale = 2f)
    fun history_undo_font_200() = capture("history_undo_font_200") { showCleared() }

    private fun ScreenRobot.showCleared() {
        val clear = {
            state = state.copy(history = emptyList())
            val undo = {}
            undo
        }
        show(ounces, 0, actions = ScreenActions(onClearHistory = clear))
        rule.openPage(R.string.history)
        rule.onNodeWithText("Clear").performClick()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun history_long() = capture("history_long") {
        show(ounces, 0)
        val entries = listOf("9.99 usd/mo over 1 year", "3 pm Tokyo", "750 ml * 12 + 3 l * 4 + 5 gal * 2 in liters")
        state = state.copy(history = entries.map { HistoryEntry(it, result(it).answers.first().text) } + earlier * 4)
        rule.openPage(R.string.history)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun settings() = capture("settings") { openSettings() }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun settings_dark() = capture("settings_dark") { openSettings(dark = true) }

    @Test
    @Config(fontScale = 2f)
    fun settings_font_200() = capture("settings_font_200") { openSettings() }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun settings_tablet() = capture("settings_tablet") { openSettings() }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun settings_tablet_dark() = capture("settings_tablet_dark") { openSettings(dark = true) }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun pages_menu() = captureWindows("pages_menu") {
        show(ounces, 340)
        openPages()
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_pages_menu() = captureWindows("arabic_pages_menu") {
        showIn("ar", "5 أميال + 300 متر")
        openPages()
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun add_language() = capture("add_language") {
        openSettings(keyboard = 340)
        rule.onNodeWithText("Add language").performClick()
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_settings() = capture("arabic_settings") {
        show(null)
        rule.openPage(R.string.settings)
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun about() = capture("about") {
        openSettings()
        rule.onNodeWithText("About").performClick()
    }

    @Test
    @Config(fontScale = 2f)
    fun about_font_200() = capture("about_font_200") {
        openSettings()
        rule.onNodeWithText("About").performScrollTo().performClick()
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_about() = capture("arabic_about") {
        show(null)
        rule.openPage(R.string.settings)
        rule.onNodeWithText("حول التطبيق").performClick()
    }

    private fun ScreenRobot.openSettings(dark: Boolean = false, keyboard: Int = 0) {
        show(null, keyboard, dark)
        rule.openPage(R.string.settings)
    }

    /** One of the answers is in several units. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_combined() = capture("phone_combined") {
        show(result("176 cm"), 340, units = unitsAt("176 cm"))
    }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_combined_angle() = capture("phone_combined_angle") { show(result("34.12345 deg"), 340) }

    /** The query is only a date: its day of the week leads, then the distance. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_date() = capture("phone_date") { show(result("jan 5"), 340) }

    /** A date is copied without its day, with it, and for other programs. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun date_copy_menu() = captureWindows("date_copy_menu") {
        show(result("day of week May 1 2030"), 340)
        longPress(rule.onNodeWithTag(Tags.ANSWER))
        waitForWays(3)
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_date() = capture("arabic_date") { showIn("ar", "التاريخ في سياتل") }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic() = capture("arabic") { showIn("ar", "5 أميال + 300 متر") }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_moment() = capture("arabic_moment") { showIn("ar", "3 م طوكيو") }

    /** The answer is negative, and the line has no words from right to left. */
    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_formula() = capture("arabic_formula") { showIn("ar", "(5 - 3 * 2^3) usd") }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_menu() = captureWindows("arabic_menu") {
        showIn("ar", "3 كم - 180 باوند / 2 باوند * 4 كم")
        openReadings()
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_empty() = capture("arabic_empty") { show(null, 340, units = unitsAt("", language = "ar")) }

    @Test
    @Config(qualifiers = "ko-rKR-w411dp-h915dp-mdpi")
    fun korean_empty() = capture("korean_empty") { show(null, 340, units = unitsAt("", language = "ko")) }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_history() = capture("arabic_history") {
        val texts = listOf("5 أميال بالكيلومتر", "sqrt(3^2 + 4^2)", "20 دولار باليورو", "3 م طوكيو")
        show(null, 0, history = texts.map { HistoryEntry(it, result(it, language = "ar").answers.first().text) })
        rule.openPage(R.string.history)
    }

    @Test
    @Config(qualifiers = "ja-rJP-w411dp-h915dp-mdpi")
    fun japanese() = capture("japanese") { showIn("ja", "明日の午後3時 東京") }

    @Test
    @Config(qualifiers = "ja-rJP-w411dp-h915dp-mdpi")
    fun japanese_empty() = capture("japanese_empty") { show(null, 340, units = unitsAt("", language = "ja")) }

    /** Vowel signs above, below and before the letters. */
    @Test
    @Config(qualifiers = "hi-rIN-w411dp-h915dp-mdpi")
    fun hindi_vowel_signs() = capture("hindi_vowel_signs") { showIn("hi", "5 फुट 3 इंच सेमी में") }

    @Test
    @Config(qualifiers = "es-rES-w411dp-h915dp-mdpi")
    fun spanish_readings() = capture("spanish_readings") { showIn("es", "sin(30)") }

    @Test
    @Config(qualifiers = "es-rES-w411dp-h915dp-mdpi")
    fun spanish_empty() = capture("spanish_empty") { show(null, 340, units = unitsAt("", language = "es")) }

    /** Long words on a narrow screen. */
    @Test
    @Config(qualifiers = "de-rDE-w360dp-h640dp-mdpi")
    fun german_empty() = capture("german_empty") { show(null, 260, units = unitsAt("", language = "de")) }

    private fun ScreenRobot.showIn(language: String, text: String) =
        show(result(text, language = language), 340, units = unitsAt(text, language = language))

    /** The main answer has two lines. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_moment() = capture("phone_moment") { show(result("3 pm Tokyo"), 340) }

    /** 60 dp are left between the status bar and the keyboard. */
    @Test
    @Config(qualifiers = "w360dp-h400dp-mdpi")
    fun split_low() = capture("split_low") { show(ounces, 316) }

    /** A common phone, whose keyboard has a strip of suggestions. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_row() = capture("phone_row") { show(result("50 AUD"), 340, units = unitsAt("50 AUD", ownUnits)) }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_empty() = capture("phone_empty") { show(null, 340) }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_empty_dark() = capture("phone_empty_dark") { show(null, 340, dark = true) }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun phone_empty_no_keyboard() = capture("phone_empty_no_keyboard") { show(null, 0) }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun settings_crash() = capture("settings_crash") { openSettingsAfterCrash("date in seattle") }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_settings_crash() = capture("arabic_settings_crash") { openSettingsAfterCrash("5 أميال + 300 متر") }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun crash_report() = capture("crash_report") { openCrashReport("date in seattle") }

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun crash_report_dark() = capture("crash_report_dark") { openCrashReport("date in seattle", dark = true) }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun arabic_crash_report() = capture("arabic_crash_report") { openCrashReport("5 أميال + 300 متر") }

    /** Long words, large letters and a long query. */
    @Test
    @Config(qualifiers = "es-rES-w360dp-h640dp-mdpi", fontScale = 2f)
    fun crash_report_font_200() = capture("crash_report_font_200") { openCrashReport(MANY_WORDS) }

    private fun ScreenRobot.openSettingsAfterCrash(query: String, dark: Boolean = false) {
        settings = settings.copy(crashTime = crashTime)
        crashQuery = query
        show(null, dark = dark)
        rule.openPage(R.string.settings)
    }

    private fun ScreenRobot.openCrashReport(query: String, dark: Boolean = false) {
        openSettingsAfterCrash(query, dark)
        val name = RuntimeEnvironment.getApplication().getString(R.string.crash_report)
        rule.onNode(hasScrollAction()).performScrollToNode(hasText(name))
        rule.onNodeWithText(name).performClick()
    }

    /** An amount in two taps: `50`, then AUD, then USD. */
    @Test
    fun row_empty() = captureRow("row_empty", "")

    @Test
    fun row_number() = captureRow("row_number", "50")

    @Test
    fun row_amount() = captureRow("row_amount", "50 AUD")

    private fun captureRow(name: String, text: String) = capture(name) {
        val outcome = outcomeOf(text, calculated(text, favourites = ownUnits))
        show((outcome as? Outcome.Success)?.result, 260, units = unitsAt(text, ownUnits))
    }

    private operator fun <T> List<T>.times(count: Int): List<T> = List(count) { this }.flatten()

    private val ownUnits = usesOf("AUD", "USD", "nautical-mile", "kilometer")

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi")
    fun landscape() = capture("landscape") { show(francs, 200) }

    @Test
    @Config(qualifiers = "w640dp-h360dp-land-mdpi", fontScale = 2f)
    fun landscape_font_200() = capture("landscape_font_200") { show(long, 200) }

    /** A common phone on its side. */
    @Test
    @Config(qualifiers = "w915dp-h411dp-land-mdpi")
    fun phone_landscape() = capture("phone_landscape") { show(francs, 210) }

    @Test
    @Config(qualifiers = "w841dp-h701dp-land-mdpi")
    fun foldable() = capture("foldable") { show(francs, 330) }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun tablet() = capture("tablet") { show(francs, 380) }

    /** With the menus, which have windows of their own. */
    @OptIn(ExperimentalRoborazziApi::class)
    private fun captureWindows(name: String, prepare: ScreenRobot.() -> Unit) {
        screen.prepare()
        rule.mainClock.advanceTimeBy(1_000)
        captureScreenRoboImage("src/test/screenshots/$name.png")
    }

    private fun capture(name: String, prepare: ScreenRobot.() -> Unit) {
        screen.prepare()
        rule.waitForIdle()
        rule.mainClock.autoAdvance = false
        rule.onAllNodes(isRoot()).onFirst().captureRoboImage("src/test/screenshots/$name.png")
    }
}
