package net.akazakov.unitcast.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.ResolvedTextDirection
import net.akazakov.unitcast.calculation.UnitWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** On a screen that goes from right to left, a unit still has its signs where its own letters expect them. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
class LabelDirectionTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    @Test
    fun `a button shows the signs of a unit in their places`() = check("كم/س")

    @Test
    @Config(qualifiers = "iw-ldrtl-w411dp-h915dp-mdpi")
    fun `the mark inside a Hebrew abbreviation stays between its letters`() = check("כ״ס/ק״ג")

    /** The signs without letters, and a unit in the letters of the [own] language. */
    private fun check(own: String) {
        val labels = listOf("°C", "$/h", "m²", "°", "%", "′", own)
        screen.show(null, 340)
        screen.state = screen.state.copy(units = labels.map { UnitWord(it, it) })
        rule.waitForIdle()
        val texts = rule.onAllNodes(hasAnyAncestor(hasTestTag(Tags.UNIT)), useUnmergedTree = true)
        val shown = List(texts.fetchSemanticsNodes().size) { index ->
            val layouts = mutableListOf<TextLayoutResult>()
            texts[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val layout = layouts.single()
            // The characters as the eye meets them from the left.
            val text = layout.layoutInput.text.text
            assertEquals(text.isRightToLeft(), layout.getParagraphDirection(0) == ResolvedTextDirection.Rtl)
            text.indices.sortedBy { layout.getBoundingBox(it).left }.joinToString("") { "${text[it]}" }
        }
        assertEquals(labels.dropLast(1) + labels.last().reversed(), shown)
    }
}
