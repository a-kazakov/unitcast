package net.akazakov.unitcast.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performFirstLinkClick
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
        onOpen = { events += "open ${it.text}" },
        onClearHistory = { events += "clear history" },
    )

    @Test
    fun `a tap copies the answer and confirms it`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithText("0.5 lb").performClick()
        val clipboard = rule.activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        assertEquals("0.5 lb", clipboard.primaryClip?.getItemAt(0)?.text)
        assertEquals(listOf("copy lb"), events)
    }

    @Test
    fun `an ambiguous word offers its readings`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithTag(Tags.PARSED).performFirstLinkClick()
        rule.onNodeWithText("ounces").assertIsSelected()
        rule.onNodeWithText("US fluid ounces").performClick()
        assertEquals(listOf("pick 2:4:1*fluid-ounce^1"), events)
        assertEquals(0, rule.onAllNodesWithTag(Tags.READING).fetchSemanticsNodes().size)
    }

    @Test
    fun `back closes the readings`() {
        screen.show(ounces, 310, actions = actions)
        rule.onNodeWithTag(Tags.PARSED).performFirstLinkClick()
        assertEquals(2, rule.onAllNodesWithTag(Tags.READING).fetchSemanticsNodes().size)
        rule.runOnUiThread { rule.activity.onBackPressedDispatcher.onBackPressed() }
        rule.waitForIdle()
        assertEquals(0, rule.onAllNodesWithTag(Tags.READING).fetchSemanticsNodes().size)
    }

    @Test
    fun `history, clear, keys and done`() {
        screen.show(null, 310, actions = actions)
        rule.onAllNodesWithTag(Tags.HISTORY).onFirst().performClick()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("240 miles at 60 mph")
        rule.onNodeWithContentDescription("In").performClick()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("240 miles at 60 mph in ")
        rule.onNodeWithTag(Tags.FIELD).performImeAction()
        rule.onNodeWithContentDescription("Clear").performClick()
        assertEquals("", screen.field.text.toString())
        assertEquals(listOf("open 240 miles at 60 mph", "done", "clear"), events)
    }

    @Test
    fun `an error is named and the old answers cannot be copied`() {
        screen.show(ounces, 310, actions = actions)
        screen.state = screen.state.copy(problem = Problem("8 oz", Span(2, 4), Problem.Kind.UnknownWord))
        rule.onNodeWithTag(Tags.PARSED).assertTextEquals("Unknown word")
        rule.onNodeWithTag(Tags.FIELD).assert(SemanticsMatcher.expectValue(SemanticsProperties.Error, "Unknown word"))
        rule.onNodeWithTag(Tags.ANSWER).assertIsNotEnabled()
    }
}
