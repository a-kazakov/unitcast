package net.akazakov.unitcast.ui

import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.FontScale
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.then
import androidx.compose.ui.text.TextLayoutResult
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import net.akazakov.unitcast.ui.theme.UnitcastTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

internal const val STATUS_BAR = 24
internal const val NAVIGATION_BAR = 24

/** Shows the screen in the window of the test device (use `mdpi`, so that 1 px is 1 dp) above a keyboard. */
internal class ScreenRobot(private val rule: ComposeContentTestRule) {
    var keyboard by mutableIntStateOf(0)
    var state by mutableStateOf(ScreenState())
    lateinit var field: TextFieldState

    fun show(
        result: Result?,
        keyboard: Int = 0,
        fontScale: Float = 1f,
        dark: Boolean = false,
        actions: ScreenActions = ScreenActions(),
    ) {
        this.keyboard = keyboard
        state = ScreenState(result, history = earlier)
        field = TextFieldState(result?.text.orEmpty())
        rule.setContent {
            val window = DeviceConfigurationOverride.WindowInsets(insets())
            DeviceConfigurationOverride(window then DeviceConfigurationOverride.FontScale(fontScale)) {
                // Dynamic colour depends on the system image, so the tests use the static schemes.
                UnitcastTheme(darkTheme = dark, dynamicColor = false) { UnitcastContent(state, field, actions) }
            }
        }
    }

    private fun insets() = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, keyboard))
        .build()

    val options: List<Rect>
        get() = rule.onAllNodesWithTag(Tags.OPTION).fetchSemanticsNodes().map { it.boundsInRoot }

    fun bounds(tag: String): Rect = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** The query, the formula and the answer are inside the free area, do not overlap, and show all of their text. */
    fun assertNothingIsClipped() {
        val root = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        val bottom = root.bottom - maxOf(keyboard, NAVIGATION_BAR)
        val parts = listOf(Tags.FIELD, Tags.PARSED, Tags.ANSWER).map(::bounds)
        (parts + options).forEach { part ->
            assertTrue("$part is outside of the free area of $root", part.top >= STATUS_BAR && part.bottom <= bottom)
            assertTrue("$part is empty", part.width > 0 && part.height > 0)
        }
        assertTrue("overlap: $parts", parts.zipWithNext().all { (upper, lower) -> upper.bottom <= lower.top })
        listOf(hasTestTag(Tags.FIELD), hasTestTag(Tags.PARSED)).forEach { assertWholeText(rule.onNode(it)) }
        rule.onAllNodes(hasAnyAncestor(hasTestTag(Tags.ANSWER)), useUnmergedTree = true).let { texts ->
            repeat(texts.fetchSemanticsNodes().size) { assertWholeText(texts[it]) }
        }
    }

    private fun assertWholeText(text: SemanticsNodeInteraction) {
        val node = text.fetchSemanticsNode()
        if (SemanticsActions.GetTextLayoutResult !in node.config) return
        val layouts = mutableListOf<TextLayoutResult>()
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val layout = layouts.single()
        // The field scrolls sideways, so only its height counts.
        assertFalse(
            "${layout.layoutInput.text} is cut off",
            layout.didOverflowHeight || layout.multiParagraph.height > node.size.height + 1,
        )
    }
}
