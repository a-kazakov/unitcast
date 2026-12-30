package net.akazakov.unitcast.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import net.akazakov.unitcast.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val SMALL_PHONE = "w360dp-h640dp-mdpi"
private const val PHONE = "w411dp-h915dp-mdpi"
private const val LANDSCAPE = "w640dp-h360dp-land-mdpi"

@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class ExamplesTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val screen = ScreenRobot(rule)

    @Test
    fun `every example has an answer`() {
        val queries = rule.activity.resources.getStringArray(R.array.examples).asList()
        assertEquals(queries, examples().map { it.text })
    }

    @Test
    fun `phone, keyboard open`() = check(rows = 8, keyboard = 340)

    @Test
    fun `phone, keyboard closed`() = check(rows = 10, keyboard = 0)

    @Test
    @Config(fontScale = 2f)
    fun `phone, keyboard open, large font`() = check(rows = 8, keyboard = 340)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard open`() = check(rows = 4, keyboard = 260)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard closed`() = check(rows = 9, keyboard = 0)

    @Test
    @Config(qualifiers = SMALL_PHONE, fontScale = 2f)
    fun `small phone, keyboard open, large font`() = check(rows = 4, keyboard = 260)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard open`() = check(rows = 1, keyboard = 200)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard closed`() = check(rows = 5, keyboard = 0)

    @Test
    @Config(qualifiers = LANDSCAPE, fontScale = 2f)
    fun `landscape, keyboard open, large font`() = check(rows = 1, keyboard = 200)

    /** Expects the first [rows] examples, whole, between the field and the keys, and a layout that never moves. */
    private fun check(rows: Int, keyboard: Int) {
        screen.show(null, keyboard)
        val field = screen.bounds(Tags.FIELD)
        val keys = screen.bounds(Tags.KEYS)
        val shown = rule.onAllNodesWithTag(Tags.EXAMPLE)
        val places = shown.fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(rows, places.size)
        examples().take(rows).forEachIndexed { index, example ->
            shown[index].assertTextEquals(example.text, example.answer)
        }
        places.forEach { place ->
            assertTrue("$place is too low", place.height >= 48)
            assertTrue("$place is not between $field and $keys", !place.overlaps(field) && place.bottom <= keys.top)
        }
        assertTrue("overlap: $places", places.zipWithNext().all { (upper, lower) -> upper.bottom <= lower.top })
        screen.assertWholeTexts(Tags.EXAMPLE)

        rule.onNodeWithTag(Tags.FIELD).performTextInput("8")
        assertGone(field, keys)
    }

    private fun assertGone(field: Rect, keys: Rect) {
        rule.onNodeWithTag(Tags.EXAMPLE).assertDoesNotExist()
        assertEquals(field, screen.bounds(Tags.FIELD))
        assertEquals(keys, screen.bounds(Tags.KEYS))
    }

    @Test
    fun `a tap types the query, and the field keeps the focus and the keyboard`() {
        val tapped = mutableListOf<String>()
        screen.show(null, 340, actions = ScreenActions(onExample = { tapped += it.text }))
        rule.onNodeWithText("20% off 80")
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals("20% off 80").assertIsFocused()
        assertEquals(TextRange("20% off 80".length), screen.field.selection)
        assertEquals(listOf("20% off 80"), tapped)
        rule.onNodeWithTag(Tags.EXAMPLE).assertDoesNotExist()
    }

    @Test
    fun `the examples return at once when the field is cleared, and cover no old answer`() {
        screen.show(ounces, 340)
        rule.onNodeWithTag(Tags.EXAMPLE).assertDoesNotExist()
        // The state still has the result of the old text here.
        rule.onNodeWithContentDescription("Clear").performClick()
        rule.onAllNodesWithTag(Tags.EXAMPLE).onFirst().assertExists()
        listOf(Tags.PARSED, Tags.ANSWER, Tags.OPTION).forEach { rule.onNodeWithTag(it).assertDoesNotExist() }
    }
}
