package net.akazakov.unitcast.ui

import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val SPEED = "(3 g + 4 g) / (2 ml + 3 ml) in g/ml"
private const val PLACES = "3 pm Portland in UTC"

/** An ambiguous word in the formula. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class ReadingsControlTest {
    @get:Rule
    val rule = createAndroidComposeRule<ComponentActivity>()
    private val screen = ScreenRobot(rule)

    private fun words() = rule.onAllNodesWithTag(Tags.WORD).fetchSemanticsNodes()

    private fun tapAt(place: Offset) {
        rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(place) }
        rule.waitForIdle()
    }

    private fun isMenuOpen() = rule.onAllNodesWithTag(Tags.READING).fetchSemanticsNodes().isNotEmpty()

    @Test
    fun `it is a dropdown list with the current reading, and says whether it is open`() {
        screen.show(ounces, 260)
        val word = rule.onNodeWithTag(Tags.WORD)
        word.assertTextEquals("ounces").assertHasClickAction()
            .assert(SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.DropdownList))
            .assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Collapse))
        word.performSemanticsAction(SemanticsActions.Expand)
        assertTrue(isMenuOpen())
        word.assert(SemanticsMatcher.keyNotDefined(SemanticsActions.Expand))
        word.performSemanticsAction(SemanticsActions.Collapse)
        assertFalse(isMenuOpen())
    }

    @Test
    fun `only words with several readings are controls`() {
        screen.show(result("\$12/day in eur"), 260)
        rule.onNodeWithTag(Tags.WORD).assertTextEquals("USD")
        screen.state = ScreenState(result("50 SEK USD"))
        rule.onNodeWithTag(Tags.WORD).assertDoesNotExist()
    }

    /** Further typing must not move the formula. */
    @Test
    fun `while the formula is old, the control stays in place and does nothing`() {
        screen.show(ounces, 260)
        val before = screen.bounds(Tags.WORD)
        screen.openReadings()
        screen.state = screen.state.copy(isStale = true)
        assertFalse(isMenuOpen())
        rule.onNodeWithTag(Tags.WORD).assertIsNotEnabled()
        assertEquals(before, screen.bounds(Tags.WORD))
    }

    @Test
    fun `a tap near the word opens the menu, but the field and the answer keep their taps`() {
        screen.show(ounces, 260)
        val word = rule.onNodeWithTag(Tags.WORD).fetchSemanticsNode()
        assertTrue("${word.touchBoundsInRoot}", word.touchBoundsInRoot.height >= 48)
        assertTrue("${word.touchBoundsInRoot}", word.touchBoundsInRoot.width >= 48)
        val place = word.boundsInRoot
        tapAt(Offset(place.center.x, word.touchBoundsInRoot.top + 2))
        assertTrue(isMenuOpen())
        rule.onNodeWithTag(Tags.WORD).performSemanticsAction(SemanticsActions.Collapse)
        tapAt(Offset(place.center.x, screen.bounds(Tags.ANSWER).top + 1))
        assertFalse(isMenuOpen())
    }

    @Test
    fun `neighbours do not overlap, and each tap opens the nearest one`() {
        screen.show(result(SPEED), 260)
        val places = words().map { it.boundsInRoot }
        assertEquals(4, places.size)
        places.forEachIndexed { index, place ->
            places.drop(index + 1).forEach { assertFalse("$place covers $it", place.overlaps(it)) }
            tapAt(place.bottomRight - Offset(2f, 2f))
            val open = rule.onAllNodesWithTag(Tags.WORD).fetchSemanticsNodes()
                .indexOfFirst { SemanticsActions.Collapse in it.config }
            assertEquals(index, open)
            rule.onAllNodesWithTag(Tags.WORD)[index].performSemanticsAction(SemanticsActions.Collapse)
        }
    }

    @Test
    fun `long names are whole and inside the line`() = checkWholeNames()

    @Test
    @Config(fontScale = 2f)
    fun `long names are whole and inside the line, large font`() = checkWholeNames()

    private fun checkWholeNames() {
        screen.show(ounces, 260)
        listOf(SPEED, PLACES, "\$12/day in eur").forEach { query ->
            screen.state = ScreenState(result(query))
            rule.waitForIdle()
            screen.assertNothingIsClipped()
            screen.assertWholeTexts(Tags.WORD)
            val line = screen.bounds(Tags.PARSED)
            words().map { it.boundsInRoot }.forEach { assertTrue("$it is not in $line", line.holds(it)) }
        }
    }

    private fun Rect.holds(other: Rect) =
        left <= other.left && other.right <= right && top - 1 <= other.top && other.bottom <= bottom + 1

    @Test
    fun `the text of the formula has the names, and no line ends between a word and what goes with it`() {
        fun textOf(query: String) = with(result(query)) { FormulaText(parsed, words) }
        assertEquals("8 ounces", textOf("8 oz").text.text)
        val rate = textOf("(3 g + 4 g) / 2 m^2")
        assertEquals("(3 grams + 4 grams\u2060) ÷ 2 meters\u2060^2", rate.text.text)
        assertEquals(listOf("grams", "grams", "meters"), rate.words.values.map { it.name })
    }
}
