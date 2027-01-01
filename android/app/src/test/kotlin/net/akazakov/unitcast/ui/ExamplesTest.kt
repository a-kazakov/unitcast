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
import net.akazakov.unitcast.data.Example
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
    fun `phone, keyboard open`() = check(rows = 6, keyboard = 340)

    @Test
    fun `phone, keyboard closed`() = check(rows = 10, keyboard = 0)

    @Test
    @Config(fontScale = 2f)
    fun `phone, keyboard open, large font`() = check(rows = 4, keyboard = 340)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard open`() = check(rows = 2, keyboard = 260)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard closed`() = check(rows = 7, keyboard = 0)

    @Test
    @Config(qualifiers = SMALL_PHONE, fontScale = 2f)
    fun `small phone, keyboard open, large font`() = check(rows = 3, keyboard = 260, isExplained = false)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard open`() = check(rows = 0, keyboard = 200, isExplained = false)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard closed`() = check(rows = 3, keyboard = 0, isExplained = false)

    @Test
    @Config(qualifiers = LANDSCAPE, fontScale = 2f)
    fun `landscape, keyboard open, large font`() = check(rows = 0, keyboard = 200, isExplained = false)

    /**
     * Expects the first [rows] examples, whole and in the order of their groups, between the field and the keys, below
     * the whole explanation if there is one, and a layout that never moves.
     */
    private fun check(rows: Int, keyboard: Int, isExplained: Boolean = true) {
        screen.show(null, keyboard)
        val field = screen.bounds(Tags.FIELD)
        val keys = screen.bounds(Tags.KEYS)
        val shown = rule.onAllNodesWithTag(Tags.EXAMPLE)
        val places = shown.fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(rows, places.size)
        examples().take(rows).sortedBy { it.group }
            .forEachIndexed { index, example -> shown[index].assertTextEquals(ShownText(example.query).text) }
        val explanation = rule.onAllNodesWithTag(Tags.EXPLANATION).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(if (isExplained) 2 else 0, explanation.size)
        assertTrue(explanation.all { !it.overlaps(field) && it.bottom <= places.first().top })
        places.forEach { place ->
            assertTrue("$place is too low", place.height >= 48)
            assertTrue("$place is not between $field and $keys", !place.overlaps(field) && place.bottom <= keys.top)
        }
        assertTrue("overlap: $places", places.zipWithNext().all { (upper, lower) -> upper.bottom <= lower.top })
        screen.assertWholeTexts(Tags.EXAMPLE)
        screen.assertWholeTexts(Tags.EXPLANATION)

        rule.onNodeWithTag(Tags.FIELD).performTextInput("8")
        assertGone(field, keys)
    }

    private fun assertGone(field: Rect, keys: Rect) {
        listOf(Tags.EXAMPLE, Tags.EXPLANATION).forEach { rule.onNodeWithTag(it).assertDoesNotExist() }
        assertEquals(field, screen.bounds(Tags.FIELD))
        assertEquals(keys, screen.bounds(Tags.KEYS))
    }

    @Test
    fun `a different height adds or removes rows, and swaps none`() {
        fun shown() = rule.onAllNodesWithTag(Tags.EXAMPLE).fetchSemanticsNodes()
            .map { node -> node.config[SemanticsProperties.Text].single().text }
        screen.show(null, keyboard = 0)
        val many = shown()
        screen.keyboard = 340
        rule.waitForIdle()
        val few = shown()
        assertTrue("$few of $many", few.size < many.size && few == many.filter { it in few })
        screen.keyboard = 0
        rule.waitForIdle()
        assertEquals(many, shown())
    }

    @Test
    fun `there are no examples before the languages are known`() {
        screen.show(null, 340)
        screen.state = screen.state.copy(languages = null, examples = null)
        rule.onNodeWithTag(Tags.EXAMPLE).assertDoesNotExist()
    }

    @Test
    fun `a tap types the query, and the field keeps the focus and the keyboard`() {
        val tapped = mutableListOf<String>()
        val query = "20% off 80"
        screen.show(
            null,
            340,
            actions = ScreenActions(onExample = { tapped += it }),
            examples = listOf(Example(3, query)),
        )
        rule.onNodeWithText(query)
            .assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button))
            .performClick()
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals(query).assertIsFocused()
        assertEquals(TextRange(query.length), screen.field.selection)
        assertEquals(listOf(query), tapped)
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
