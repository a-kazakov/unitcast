package net.akazakov.unitcast.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment.Companion.BottomCenter
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color.Companion.Gray
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.DeviceConfigurationOverride
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.SemanticsNodeInteractionsProvider
import androidx.compose.ui.test.WindowInsets
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.graphics.Insets
import androidx.core.view.WindowInsetsCompat
import net.akazakov.unitcast.R
import net.akazakov.unitcast.calculation.UnitWord
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.model.LocalModel
import net.akazakov.unitcast.ui.theme.UnitcastTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.ZoneId

internal const val STATUS_BAR = 24
internal const val NAVIGATION_BAR = 24
private const val WAIT_MILLIS = 10_000L

/** Shows the screen in the window of the test device (use `mdpi`, so that 1 px is 1 dp) above a keyboard. */
internal class ScreenRobot(private val rule: ComposeContentTestRule) {
    var keyboard by mutableIntStateOf(0)

    /** Less than the window of the test device, if it is specified. */
    var width by mutableStateOf(Dp.Unspecified)
    var state by mutableStateOf(ScreenState())
    lateinit var field: TextFieldState

    /** The last query before the crash, for the page with the report. */
    var crashQuery: String? = null
    var settings by mutableStateOf(
        SettingsState(
            listOf("en", "ja"),
            listOf("ar", "de", "en", "es", "ja"),
            today,
            version = "1.2.3",
            model = LocalModel.Status.Available,
        ),
    )

    fun show(
        result: Result?,
        keyboard: Int = 0,
        dark: Boolean = false,
        actions: ScreenActions = ScreenActions(),
        units: List<UnitWord> = unitsAt(result?.text.orEmpty()),
        history: List<HistoryEntry> = earlier,
        examples: List<Example> = examples(),
    ) {
        this.keyboard = keyboard
        state = ScreenState(
            result,
            history = history,
            units = units,
            languages = listOf(appLanguage()),
            examples = examples,
        )
        field = TextFieldState(result?.text.orEmpty())
        rule.setContent {
            DeviceConfigurationOverride(DeviceConfigurationOverride.WindowInsets(insets())) {
                UnitcastTheme(state.languages.orEmpty(), darkTheme = dark) {
                    Box(Modifier.width(width)) {
                        UnitcastContent(
                            state,
                            field,
                            actions,
                            settings = { settings },
                            crashReport = { onBack ->
                                CrashReportScreen(
                                    crashQuery,
                                    withQuery = true,
                                    {},
                                    {},
                                    {},
                                    onBack,
                                )
                            },
                        )
                        // In screenshots, this hides what a real keyboard would hide.
                        Box(
                            Modifier.align(BottomCenter).fillMaxWidth().height(this@ScreenRobot.keyboard.dp).background(
                                Gray,
                            ),
                        )
                    }
                }
            }
        }
        // Without a keyboard, the examples come a little later. After twice the time, the cursor can be seen again.
        if (keyboard == 0 && result == null) rule.mainClock.advanceTimeBy(KEYBOARD_MILLIS * 2)
    }

    /** Taps the first ambiguous word of the formula. */
    fun openReadings() {
        rule.onAllNodesWithTag(Tags.WORD).onFirst().performClick()
        rule.waitForIdle()
    }

    /** Opens the menu with the other pages. */
    fun openPages() {
        rule.onNodeWithContentDescription(RuntimeEnvironment.getApplication().getString(R.string.more_options))
            .performClick()
        rule.waitForIdle()
    }

    /** Opens the menu of an [answer]. */
    fun longPress(answer: SemanticsNodeInteraction) {
        answer.performTouchInput { longClick() }
        rule.waitForIdle()
    }

    /** The number with many digits comes into the open menu when it is calculated. */
    fun waitForWays(count: Int) {
        rule.waitUntil(WAIT_MILLIS) { rule.onAllNodesWithTag(Tags.COPY).fetchSemanticsNodes().size == count }
    }

    private fun insets() = WindowInsetsCompat.Builder()
        .setInsets(WindowInsetsCompat.Type.statusBars(), Insets.of(0, px(STATUS_BAR), 0, 0))
        .setInsets(WindowInsetsCompat.Type.navigationBars(), Insets.of(0, 0, 0, px(NAVIGATION_BAR)))
        .setInsets(WindowInsetsCompat.Type.ime(), Insets.of(0, 0, 0, px(keyboard)))
        .build()

    private fun px(dp: Int): Int = (dp * RuntimeEnvironment.getApplication().resources.displayMetrics.density).toInt()

    val options: List<Rect>
        get() = rule.onAllNodesWithTag(Tags.OPTION).fetchSemanticsNodes().map { it.boundsInRoot }

    fun bounds(tag: String): Rect = rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    /** The query, the formula and the answer are inside the free area, do not overlap, and show all of their text. */
    fun assertNothingIsClipped() {
        val root = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        val bottom = root.bottom - maxOf(keyboard, NAVIGATION_BAR)
        val parts = listOf(Tags.FIELD, Tags.PARSED, Tags.ANSWER).map(::bounds)
        val all = parts + options
        all.forEach { part ->
            assertTrue("$part is outside of the free area of $root", part.top >= STATUS_BAR && part.bottom <= bottom)
            assertTrue("$part is empty", part.width > 0 && part.height > 0)
        }
        all.forEachIndexed { index, part ->
            all.drop(index + 1).forEach { other -> assertFalse("$part covers $other", part.overlaps(other)) }
        }
        listOf(hasTestTag(Tags.FIELD), hasTestTag(Tags.PARSED)).forEach { assertWholeText(rule.onNode(it)) }
        assertWholeTexts(Tags.ANSWER)
    }

    /** No text of the parts with this [tag] is cut off. */
    fun assertWholeTexts(tag: String) {
        val texts = rule.onAllNodes(hasTestTag(tag).or(hasAnyAncestor(hasTestTag(tag))), useUnmergedTree = true)
        repeat(texts.fetchSemanticsNodes().size) { assertWholeText(texts[it]) }
    }

    /** The row is whole, as wide as the window, ends right above the keyboard, and covers nothing. */
    fun assertKeysAreAboveTheKeyboard() {
        val root = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        val keys = bounds(Tags.KEYS)
        assertTrue("$keys is too low", keys.height >= 48)
        assertEquals(root.bottom - maxOf(keyboard, NAVIGATION_BAR) - Gap.value, keys.bottom, 1f)
        assertEquals(root.left to root.right, keys.left to keys.right)
        val others = options + listOf(Tags.FIELD, Tags.PARSED, Tags.ANSWER).map(::bounds)
        others.forEach { assertFalse("$keys covers $it", keys.overlaps(it)) }
        val button = rule.onAllNodesWithTag(Tags.UNIT).onFirst().fetchSemanticsNode().boundsInRoot
        assertTrue("$button is cut off in $keys", button.top >= keys.top && button.bottom <= keys.bottom)
    }

    /** The width in one line of the first text of the part with this [tag]. It is a measure of the size of its font. */
    fun lineWidthOf(tag: String): Float {
        val texts = rule.onAllNodes(hasTestTag(tag).or(hasAnyAncestor(hasTestTag(tag))), useUnmergedTree = true)
        return texts.fetchSemanticsNodes().indices.firstNotNullOf { layoutOf(texts[it]) }
            .multiParagraph.maxIntrinsicWidth
    }

    private fun layoutOf(text: SemanticsNodeInteraction): TextLayoutResult? {
        if (SemanticsActions.GetTextLayoutResult !in text.fetchSemanticsNode().config) return null
        val layouts = mutableListOf<TextLayoutResult>()
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        return layouts.single()
    }

    private fun assertWholeText(text: SemanticsNodeInteraction) {
        val node = text.fetchSemanticsNode()
        val layout = layoutOf(text) ?: return
        // The field scrolls sideways, so only its height counts.
        assertFalse(
            "${layout.layoutInput.text} is cut off",
            layout.isLineEllipsized(layout.lineCount - 1) || layout.didOverflowHeight ||
                layout.multiParagraph.height > node.size.height + 1,
        )
    }
}

/** Opens the page with this [name] by its button, which is in a menu if the window is narrow. */
internal fun SemanticsNodeInteractionsProvider.openPage(@StringRes name: Int) {
    val resources = RuntimeEnvironment.getApplication().resources
    val menu = onAllNodesWithContentDescription(resources.getString(R.string.more_options))
    if (menu.fetchSemanticsNodes().isEmpty()) {
        onNodeWithContentDescription(resources.getString(name)).performClick()
    } else {
        menu.onFirst().performClick()
        onNodeWithText(resources.getString(name)).performClick()
    }
    // The page is there only after this.
    onAllNodes(isRoot()).fetchSemanticsNodes()
}

/** The language of the texts in this test. */
internal fun appLanguage(): String = RuntimeEnvironment.getApplication().getString(R.string.language)

/** On the day of the other samples, in the time zone of the device. */
internal val crashTime: Instant = today.atTime(14, 5).atZone(ZoneId.systemDefault()).toInstant()
