package net.akazakov.unitcast.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import net.akazakov.unitcast.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class HelpTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val screen = ScreenRobot(rule)

    @Test
    fun `the examples are what the calculator answers`() {
        rule.activity.resources.getStringArray(R.array.help_examples).forEach { example ->
            val (query, answer) = example.split(" = ")
            val outcome = outcomeOf(query, calculated(query)) as Outcome.Success
            assertEquals(example, answer, outcome.result.answers.first().text)
        }
    }

    @Test
    fun `the button is there only while the field is empty, and moves nothing`() {
        screen.show(null, 260)
        val field = screen.bounds(Tags.FIELD)
        val keys = screen.bounds(Tags.KEYS)
        val button = rule.onNodeWithText("How it works").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertTrue("$button", button.top >= field.bottom && button.bottom <= keys.top)

        rule.onNodeWithTag(Tags.FIELD).performTextInput("8")
        rule.onNodeWithText("How it works").assertDoesNotExist()
        assertEquals(field, screen.bounds(Tags.FIELD))
        assertEquals(keys, screen.bounds(Tags.KEYS))
    }

    @Test
    @Config(fontScale = 2f)
    fun `help opens on demand, and all of it can be read with a large font`() {
        screen.show(null)
        rule.onNodeWithTag(Tags.HELP).assertDoesNotExist()
        rule.onNodeWithText("How it works").performClick()
        val last = rule.activity.resources.getStringArray(R.array.help_lines).last()
        rule.onNode(hasScrollAction().and(hasAnyAncestor(hasTestTag(Tags.HELP)))).assertIsDisplayed()
        rule.onNodeWithText(last).performScrollTo().assertIsDisplayed()
        rule.onNodeWithText("Got it").assertIsDisplayed().performClick()
        rule.onNodeWithTag(Tags.HELP).assertDoesNotExist()
    }
}
