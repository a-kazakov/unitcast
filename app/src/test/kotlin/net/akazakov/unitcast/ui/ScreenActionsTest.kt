package net.akazakov.unitcast.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.BackEventCompat
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import net.akazakov.unitcast.parser.core.Span
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w412dp-h915dp-mdpi")
class ScreenActionsTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val screen = ScreenRobot(rule)
    private val events = mutableListOf<String>()
    private val actions = ScreenActions(
        onDone = { events += "done" },
        onClear = { events += "clear" },
        onCopy = { events += "copy ${it.key}" },
        onPick = { events += "pick ${it.encoded()}" },
        onShowHistory = { events += "history" },
        onOpen = { events += "open ${it.text}" },
        onClearHistory = { events += "clear history" },
    )

    @Test
    fun `a tap copies the answer and confirms it`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithText("0.5 lb").performClick()
        val clipboard = rule.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("0.5 lb", clipboard.primaryClip?.getItemAt(0)?.text)
        assertEquals(listOf("copy pound"), events)
    }

    @Test
    fun `an ambiguous word offers its readings`() {
        screen.show(ounces, 310, actions = actions)
        screen.openReadings()
        rule.onNodeWithText("ounces").assertIsSelected()
        rule.onNodeWithText("US fluid ounces").performClick()
        assertEquals(listOf("pick 2:4:1*fluid-ounce^1"), events)
        rule.onNodeWithTag(Tags.READING).assertDoesNotExist()
    }

    @Test
    fun `back closes the readings`() {
        screen.show(ounces, 310, actions = actions)
        screen.openReadings()
        back()
        rule.onNodeWithTag(Tags.READING).assertDoesNotExist()
        rule.onNodeWithTag(Tags.PARSED).assertExists()
    }

    @Test
    fun `a query from the history returns to the field`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithTag(Tags.HISTORY).assertDoesNotExist()
        rule.onNodeWithContentDescription("History").performClick()
        rule.onNodeWithTag(Tags.FIELD).assertDoesNotExist()
        rule.onAllNodesWithTag(Tags.HISTORY).onFirst().performClick()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("240 miles at 60 mph").assertIsFocused()
        assertEquals(listOf("history", "open 240 miles at 60 mph"), events)
    }

    @Test
    fun `back and the arrow close the history, and Clear stays there`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithContentDescription("History").performClick()
        rule.onNodeWithText("Clear").performClick()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertExists()
        back()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("8 oz").assertIsFocused()
        rule.onNodeWithContentDescription("History").performClick()
        rule.onNodeWithContentDescription("Back").performClick()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        assertEquals(listOf("history", "clear history", "history"), events)
    }

    @Test
    fun `the back gesture shows the main screen, and the history stays when it is cancelled`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithContentDescription("History").performClick()
        val dispatcher = rule.activity.onBackPressedDispatcher
        fun gesture(step: OnBackPressedDispatcher.() -> Unit) {
            rule.runOnUiThread { dispatcher.step() }
            rule.waitForIdle()
        }
        gesture { dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT)) }
        gesture { dispatchOnBackProgressed(BackEventCompat(90f, 100f, 0.5f, BackEventCompat.EDGE_LEFT)) }
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertExists()
        rule.onNodeWithTag(Tags.FIELD).assertExists().assertIsNotFocused()
        gesture { dispatchOnBackCancelled() }
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertExists()
        rule.onNodeWithTag(Tags.FIELD).assertDoesNotExist()
        gesture { dispatchOnBackStarted(BackEventCompat(0f, 100f, 0f, BackEventCompat.EDGE_LEFT)) }
        gesture { dispatchOnBackProgressed(BackEventCompat(90f, 100f, 0.5f, BackEventCompat.EDGE_LEFT)) }
        back()
        rule.onNodeWithTag(Tags.HISTORY_SCREEN).assertDoesNotExist()
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
    }

    private fun back() {
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
    }

    @Test
    fun `clear, keys and done`() {
        screen.show(moment, 310, actions = actions)
        rule.onNodeWithContentDescription("In").performClick()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("3 pm in Tokyo in ")
        rule.onNodeWithTag(Tags.FIELD).performImeAction()
        rule.onNodeWithContentDescription("Clear").performClick()
        assertEquals("", screen.field.text.toString())
        assertEquals(listOf("done", "clear"), events)
    }

    @Test
    fun `old answers are dimmed without an error, and cannot be copied`() {
        screen.show(ounces, 310, actions = actions)
        screen.state = screen.state.copy(isStale = true)
        rule.onNodeWithTag(Tags.PARSED).assertTextEquals("8 ounces")
        rule.onNodeWithTag(Tags.FIELD).assert(SemanticsMatcher.keyNotDefined(SemanticsProperties.Error))
        rule.onNodeWithTag(Tags.ANSWER).assertIsNotEnabled()
        rule.onAllNodesWithTag(Tags.OPTION).onFirst().assertIsNotEnabled()
    }

    @Test
    fun `an error is named and the old answers cannot be copied`() {
        screen.show(ounces, 310, actions = actions)
        val problem = Problem("8 oz", Span(2, 4), Problem.Kind.UnknownWord)
        screen.state = screen.state.copy(problem = problem, isStale = true)
        rule.onNodeWithTag(Tags.PARSED).assertTextEquals("Unknown word")
        rule.onNodeWithTag(Tags.FIELD).assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Unknown word"))
        rule.onNodeWithTag(Tags.ANSWER).assertIsNotEnabled()
    }
}
