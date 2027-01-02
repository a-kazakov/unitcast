package net.akazakov.unitcast.ui

import android.content.ClipData
import android.content.ClipboardManager
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.style.ResolvedTextDirection
import net.akazakov.unitcast.calculation.UnitWord
import net.akazakov.unitcast.data.Example
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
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

    @Test
    fun `an example is read from right to left if it has a word, and a formula from left to right`() {
        val sum = Example(5, "5 ft 4 in + 8 cm إلى ft+in")
        val degrees = Example(5, "20 °C إلى °F")
        screen.show(null, 340, examples = listOf(sum, degrees, Example(6, "2.5 kg / 8")))
        val to = "إلى".reversed()
        assertEquals(listOf("ft+in $to cm 8 + in 4 ft 5", "°F $to °C 20", "2.5 kg / 8"), shownIn(Tags.EXAMPLE))
    }

    @Test
    fun `the field shows exactly what was typed`() {
        val query = "5 ft 4 in + 8 cm إلى ft+in"
        screen.show(null, 340)
        rule.onNodeWithTag(Tags.FIELD).performTextInput(query)
        rule.onNodeWithTag(Tags.FIELD).assertTextEquals(query)
        assertEquals(query, screen.field.text.toString())
        assertEquals(TextRange(query.length), screen.field.selection)
    }

    @Test
    @Config(qualifiers = "ar-ldrtl-w411dp-h915dp-mdpi")
    fun `the first letter in the field gives the direction`() {
        screen.show(null, 340)
        val field = rule.onNodeWithTag(Tags.FIELD)
        listOf(
            "5 km إلى m" to ResolvedTextDirection.Ltr,
            "200 - 10" to ResolvedTextDirection.Ltr,
            "5 أمتار إلى km" to ResolvedTextDirection.Rtl,
        ).forEach { (query, direction) ->
            field.performTextReplacement(query)
            val layouts = mutableListOf<TextLayoutResult>()
            field.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            assertEquals(query, direction, layouts.single().getParagraphDirection(0))
        }
    }

    @Test
    fun `a copied and a cut query are as they were typed`() {
        val query = "5 ft 4 in + 8 cm إلى °C"
        screen.show(null, 340)
        val field = rule.onNodeWithTag(Tags.FIELD)
        field.performTextInput(query)
        val clipboard = RuntimeEnvironment.getApplication().getSystemService(ClipboardManager::class.java)
        listOf(SemanticsActions.CopyText, SemanticsActions.CutText).forEach { action ->
            field.performTextInputSelection(TextRange(0, query.length))
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
            field.performSemanticsAction(action)
            rule.waitForIdle()
            assertEquals(query, clipboard.primaryClip?.getItemAt(0)?.text.toString())
        }
        assertEquals("", screen.field.text.toString())
        field.performSemanticsAction(SemanticsActions.PasteText)
        rule.waitForIdle()
        assertEquals(query, screen.field.text.toString())
    }

    /** The signs without letters, and a unit in the letters of the [own] language. */
    private fun check(own: String) {
        val labels = listOf("°C", "$/h", "m²", "°", "%", "′", own)
        screen.show(null, 340)
        screen.state = screen.state.copy(units = labels.map { UnitWord(it, it) })
        rule.waitForIdle()
        assertEquals(labels.dropLast(1) + labels.last().reversed(), shownIn(Tags.UNIT))
    }

    /** The texts in the nodes with this [tag]: their characters as the eye meets them from the left. */
    private fun shownIn(tag: String): List<String> {
        val texts = rule.onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
        return List(texts.fetchSemanticsNodes().size) { charactersOf(texts[it]) }
    }

    private fun charactersOf(node: SemanticsNodeInteraction): String {
        val layouts = mutableListOf<TextLayoutResult>()
        node.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val layout = layouts.single()
        val text = layout.layoutInput.text.text
        assertEquals(text.isRightToLeft(), layout.getParagraphDirection(0) == ResolvedTextDirection.Rtl)
        val places = text.indices.filter { Character.getType(text[it]) != Character.FORMAT.toInt() }
        return places.sortedBy { layout.getBoundingBox(it).left }.joinToString("") { "${text[it]}" }
    }
}
