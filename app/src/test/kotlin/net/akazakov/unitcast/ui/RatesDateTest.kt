package net.akazakov.unitcast.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertContentDescriptionEquals
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

private const val LABEL = "Rates of Dec 27"

/** The main answer says how old the rates are only if they are older than yesterday. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w360dp-h640dp-mdpi")
class RatesDateTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    @Test
    fun `only rates that are older than yesterday have a date`() {
        fun dateOf(date: LocalDate) = result("100 swiss francs", date).oldRatesDate
        listOf(today.plusDays(1), today, today.minusDays(1)).forEach { assertEquals(null, dateOf(it)) }
        assertEquals(today.minusDays(2), dateOf(today.minusDays(2)))
        assertEquals("needs no rates", null, result("8 oz", today.minusDays(2)).oldRatesDate)
    }

    @Test
    fun `rates from today or yesterday leave the whole width to the answer`() {
        screen.show(result("100 swiss francs", today))
        rule.onNodeWithTag(Tags.ANSWER).assertTextEquals("≈115.48 USD")
        val whole = answerWidth()
        // The padding on both sides, and the icon with its distance.
        assertEquals(screen.bounds(Tags.ANSWER).width - 24 - 32, whole, 1f)

        screen.state = screen.state.copy(result = result("100 swiss francs", today.minusDays(1)))
        rule.onNodeWithTag(Tags.ANSWER).assertTextEquals("≈115.48 USD")
        assertEquals(whole, answerWidth(), 0f)

        screen.state = screen.state.copy(result = result("100 swiss francs", today.minusDays(2)))
        rule.onNodeWithTag(Tags.ANSWER).assertContentDescriptionEquals("Approximately 115.48 USD", LABEL)
        assertTrue(answerWidth() < whole)
    }

    @Test
    fun `the date has a line of its own`() = checkLines()

    @Test
    @Config(fontScale = 2f)
    fun `the date has a line of its own, large font`() = checkLines()

    private fun checkLines() {
        screen.show(result("100 swiss francs", today.minusDays(2)), keyboard = 260)
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNode(hasContentDescription(LABEL), useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val layout = layouts.single()
        val text = layout.layoutInput.text.text
        val lines = (0 until layout.lineCount).map { text.substring(layout.getLineStart(it), layout.getLineEnd(it)) }
        assertEquals(listOf("Rates of", "Dec 27"), lines.map { it.trim() })
        screen.assertNothingIsClipped()
    }

    private fun answerWidth() =
        rule.onNodeWithText("≈115.48 USD", useUnmergedTree = true).fetchSemanticsNode().size.width.toFloat()
}
