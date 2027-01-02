package net.akazakov.unitcast

import android.content.ClipboardManager
import android.text.format.DateFormat
import android.view.KeyEvent
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.runBlocking
import net.akazakov.unitcast.calculation.Response
import net.akazakov.unitcast.ui.Tags
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/** Exercise the clipboard and the long-press gesture on the packaged app. */
class AnswerCopyTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Before
    fun waitForTheCalculator() {
        // The first activity can open while the native reader is still loading.
        val calculator = (rule.activity.application as UnitcastApplication).services.calculator
        await("The calculator did not start") {
            runBlocking { calculator.calculate("1", emptyList()).response is Response.Answered }
        }
    }

    @Test
    fun clocksDatesAndMoments() {
        val previous = shell("settings get system time_12_24").trim()
        try {
            shell("settings put system time_12_24 24")
            await("The clock setting did not change") { DateFormat.is24HourFormat(rule.activity) }
            ask("3 pm", "15:00").performClick()
            copied("15:00")
            choose("15:00:00")
            ask("15:00:30", "15:00:30").performTouchInput { longClick() }
            copied("15:00:30")

            ask("Jan 5 2027", "Tuesday").performClick()
            copied("January 5, 2027")
            choose("2027-01-05")

            ask("Jan 5 2027 3 am UTC in Tokyo", "12:00").performClick()
            copied("January 5, 2027, 12:00 Tokyo")
            choose("2027-01-05T12:00:00+09:00")
            choose("2027-01-05T03:00:00Z")
            choose("1799118000")
        } finally {
            if (previous == "null") {
                shell("settings delete system time_12_24")
            } else {
                shell("settings put system time_12_24 $previous")
            }
        }
    }

    @Test
    fun aTapCopiesTheNumberAndTheMenuTheOtherWays() {
        rule.onNodeWithTag(Tags.FIELD).performClick().performTextReplacement("(1 + 2i) km / 3")
        waitUntil { rule.onAllNodes(answer).fetchSemanticsNodes().isNotEmpty() && isKeyboardOpen() }

        rule.onAllNodes(answer).onFirst().performClick()
        waitForCopy { it.startsWith("0.33") && it.endsWith("i") && "km" !in it }

        openMenu()
        InstrumentationRegistry.getInstrumentation().sendKeyDownUpSync(KeyEvent.KEYCODE_BACK)
        waitUntil { rule.onAllNodesWithTag(Tags.COPY).fetchSemanticsNodes().isEmpty() }
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        waitUntil { isKeyboardOpen() }

        openMenu()
        rule.onNode(way("(0.33")).performClick()
        waitForCopy { it.startsWith("(0.33") && it.endsWith("i) km") }

        openMenu()
        rule.onNode(way("1/3 + 2/3·i")).performClick()
        waitForCopy { it == "1/3 + 2/3·i" }

        openMenu()
        rule.onNode(way("100 digits")).performClick()
        waitForCopy { it == "0.${"3".repeat(DIGITS)} + 0.${"6".repeat(DIGITS - 1)}7i" }
    }

    private fun ask(query: String, label: String) = with(rule) {
        onNodeWithTag(Tags.FIELD).performClick().performTextReplacement(query)
        // The parsed line can have exactly the same text as the answer.
        val answer = hasTestTag(Tags.ANSWER) and hasText(label, substring = true)
        waitUntil(15_000) { onAllNodes(answer).fetchSemanticsNodes().isNotEmpty() }
        onNode(answer).assertIsDisplayed()
    }

    private fun choose(text: String) {
        rule.onNodeWithTag(Tags.ANSWER).performTouchInput { longClick() }
        rule.onNode(hasTestTag(Tags.COPY) and hasText(text)).performScrollTo().performClick()
        copied(text)
    }

    private fun copied(text: String) {
        val clipboard = checkNotNull(rule.activity.getSystemService(ClipboardManager::class.java))
        await("Expected $text on the clipboard") { clipboard.primaryClip?.getItemAt(0)?.text?.toString() == text }
        rule.waitForIdle()
    }

    private val answer = hasTestTag(Tags.ANSWER) and hasText("0.33", substring = true)

    private fun way(text: String) = hasTestTag(Tags.COPY) and hasText(text, substring = true)

    /** The longer copies appear a little later than the others. */
    private fun openMenu() {
        rule.onAllNodes(answer).onFirst().performTouchInput { longClick() }
        waitUntil { rule.onAllNodes(way("100 digits")).fetchSemanticsNodes().isNotEmpty() }
    }

    private fun waitForCopy(isExpected: (String) -> Boolean) = waitUntil {
        rule.runOnUiThread {
            val clipboard = rule.activity.getSystemService(ClipboardManager::class.java)
            clipboard.primaryClip?.getItemAt(0)?.text?.toString()?.let(isExpected) == true
        }
    }

    private fun isKeyboardOpen(): Boolean = rule.runOnUiThread {
        val root = rule.activity.window.decorView
        ViewCompat.getRootWindowInsets(root)?.isVisible(WindowInsetsCompat.Type.ime()) == true
    }

    private fun waitUntil(condition: () -> Boolean) = rule.waitUntil(TIMEOUT, condition)

    private companion object {
        const val TIMEOUT = 15_000L
        const val DIGITS = 100
    }
}
