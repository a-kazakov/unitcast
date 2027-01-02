package net.akazakov.unitcast.ui

import android.graphics.Insets
import android.view.View
import android.view.WindowInsets
import android.view.WindowInsetsAnimation
import androidx.activity.ComponentActivity
import androidx.compose.foundation.text.input.clearText
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextRange
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.ui.theme.UnitcastTheme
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
    fun `phone, keyboard open`() = check(count = 20, keyboard = 340)

    @Test
    fun `phone, keyboard closed`() = check(count = 20, keyboard = 0)

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-$PHONE")
    fun `phone from right to left`() = check(count = 20, keyboard = 340)

    @Test
    @Config(qualifiers = "hi-rIN-$PHONE")
    fun `phone with letters in the font of the system`() = check(count = 20, keyboard = 340)

    @Test
    @Config(qualifiers = "ja-rJP-$PHONE")
    fun `phone with wide letters`() = check(count = 20, keyboard = 340)

    @Test
    @Config(fontScale = 2f)
    fun `phone, keyboard open, large font`() = check(count = 10, keyboard = 340)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard open`() = check(count = 9, keyboard = 260)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard closed`() = check(count = 20, keyboard = 0)

    @Test
    @Config(qualifiers = SMALL_PHONE, fontScale = 2f)
    fun `small phone, keyboard open, large font`() = check(count = 5, keyboard = 260, isExplained = false)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard open`() = check(count = 0, keyboard = 200, isExplained = false)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard closed`() = check(count = 12, keyboard = 0)

    @Test
    @Config(qualifiers = LANDSCAPE, fontScale = 2f)
    fun `landscape, keyboard open, large font`() = check(count = 0, keyboard = 200, isExplained = false)

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun `tablet, keyboard open`() = check(count = 20, keyboard = 380)

    /**
     * Expects the first [count] examples, whole and in the order of their groups, between the field and the keys, below
     * the whole explanation if there is one, and a layout that never moves.
     */
    private fun check(count: Int, keyboard: Int, isExplained: Boolean = true) {
        screen.show(null, keyboard)
        val field = screen.bounds(Tags.FIELD)
        val keys = screen.bounds(Tags.KEYS)
        val shown = rule.onAllNodesWithTag(Tags.EXAMPLE)
        val places = chips().map { it.second }
        assertEquals(count, places.size)
        val expected = examples().take(count).sortedBy { it.group }
        assertEquals(expected.map { ShownText(it.query).text }, chips().map { it.first })
        repeat(count) { shown[it].assertHasClickAction().assert(isButton) }
        val numbers = (1..8).map { group -> expected.count { it.group == group } }
        assertTrue("groups: $numbers", numbers.max() - numbers.min() <= 1)

        val explanation = rule.onAllNodesWithTag(Tags.EXPLANATION).fetchSemanticsNodes().map { it.boundsInRoot }
        assertEquals(if (isExplained) 2 else 0, explanation.size)
        assertTrue(explanation.all { !it.overlaps(field) && it.bottom <= places.first().top })
        places.forEach { place ->
            assertTrue("$place is too low", place.height >= 34)
            assertTrue("$place is not between $field and $keys", !place.overlaps(field) && place.bottom <= keys.top)
            assertTrue("$place is not in the window", place.left >= field.left && place.right <= field.right)
        }
        assertGaps(places)
        screen.assertWholeTexts(Tags.EXAMPLE)
        screen.assertWholeTexts(Tags.EXPLANATION)

        rule.onNodeWithTag(Tags.FIELD).performTextInput("8")
        assertGone(field, keys)
    }

    /** All chips of a row are 7 dp apart, and all rows 11 dp. */
    private fun assertGaps(places: List<Rect>) {
        val rows = places.groupBy { it.center.y }.toSortedMap().values.toList()
        rows.forEach { row ->
            row.sortedBy { it.left }.zipWithNext().forEach { (one, next) ->
                assertEquals(7f, next.left - one.right, 1f)
            }
        }
        rows.zipWithNext().forEach { (upper, lower) ->
            assertEquals(11f, lower.minOf { it.top } - upper.maxOf { it.bottom }, 1f)
        }
    }

    /** The texts of the chips and their places. */
    private fun chips(): List<Pair<String, Rect>> = rule.onAllNodesWithTag(Tags.EXAMPLE).fetchSemanticsNodes()
        .map { it.config[SemanticsProperties.Text].single().text to it.boundsInRoot }

    private val isButton = SemanticsMatcher.expectValue(SemanticsProperties.Role, Role.Button)

    @Test
    fun `twenty examples fit at every start`() {
        screen.show(null, 340)
        val counts = (1..15).map { number ->
            screen.state = screen.state.copy(examples = examples(number))
            rule.waitForIdle()
            chips().size
        }
        assertEquals(setOf(20), counts.toSet())
    }

    @Test
    fun `a tap between two chips is for the nearer one`() {
        val tapped = mutableListOf<String>()
        screen.show(null, 340, actions = ScreenActions(onExample = { tapped += it }))
        val (text, place) = chips().first()
        listOf(Offset(place.right + 2, place.center.y), Offset(place.center.x, place.bottom + 4)).forEach { point ->
            rule.onAllNodes(isRoot()).onFirst().performTouchInput { click(point) }
            rule.runOnIdle { screen.field.clearText() }
        }
        assertEquals(listOf(text, text), tapped)
    }

    @Test
    fun `a tap beside a chip is not lost if the screen changes during it`() {
        val tapped = mutableListOf<Int>()
        var state by mutableIntStateOf(1)
        rule.setContent {
            val now = state
            UnitcastTheme(languages = listOf("en")) { Examples(examples(), onClick = { tapped += now }) }
        }
        val place = chips().first().second
        val root = rule.onAllNodes(isRoot()).onFirst()
        root.performTouchInput { down(Offset(place.right + 2, place.center.y)) }
        state = 2
        rule.waitForIdle()
        root.performTouchInput { up() }
        rule.runOnIdle { assertEquals(listOf(2), tapped) }
    }

    @Test
    fun `a chip that is wider than the screen gets smaller text, and then two lines`() {
        fun layoutOf(words: Int): TextLayoutResult {
            screen.state = screen.state.copy(
                examples = listOf(Example(1, List(words) { "1200 km" }.joinToString(" + "))),
            )
            rule.waitForIdle()
            screen.assertWholeTexts(Tags.EXAMPLE)
            val (_, place) = chips().single()
            val field = screen.bounds(Tags.FIELD)
            assertTrue("$place", place.left >= field.left && place.right <= field.right)
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNodeWithTag(Tags.EXAMPLE).performSemanticsAction(SemanticsActions.GetTextLayoutResult) {
                assertTrue(it(layouts))
            }
            return layouts.single()
        }
        screen.show(null, 340)
        val (usual, small, long) = listOf(3, 7, 12).map(::layoutOf)
        fun sizeOf(layout: TextLayoutResult) = layout.layoutInput.style.fontSize.value
        assertEquals(listOf(1, 1, 2), listOf(usual, small, long).map { it.lineCount })
        assertTrue(sizeOf(small) < sizeOf(usual) && sizeOf(long) < sizeOf(usual))
    }

    @Test
    fun `the explanation goes if chips with two lines leave no room for two rows below it`() {
        val long = (1..8).map { group -> Example(group, List(12) { "$group km" }.joinToString(" + ")) }
        screen.show(null, 0, examples = long)
        val counts = (450..650 step 5).mapNotNull { height ->
            screen.keyboard = height
            rule.waitForIdle()
            chips().size.takeIf { rule.onAllNodesWithTag(Tags.EXPLANATION).fetchSemanticsNodes().isNotEmpty() }
        }
        assertTrue("$counts", counts.isNotEmpty() && counts.size < 41 && counts.all { it >= 2 })
    }

    /** What Android does when a keyboard opens or closes: it tells the new height first, and then all between. */
    private inner class Movement {
        private val step = WindowInsetsAnimation(WindowInsets.Type.ime(), null, 300)

        private fun dispatch(event: View.() -> Unit) {
            rule.runOnUiThread { rule.activity.window.decorView.event() }
            rule.waitForIdle()
        }

        fun start(to: Int) {
            val limits = WindowInsetsAnimation.Bounds(Insets.NONE, Insets.of(0, 0, 0, maxOf(screen.keyboard, to)))
            dispatch { dispatchWindowInsetsAnimationPrepare(step) }
            screen.keyboard = to
            rule.waitForIdle()
            dispatch { dispatchWindowInsetsAnimationStart(step, limits) }
        }

        /** The chips while the keyboard has this [height]. */
        fun chipsAt(height: Int): List<Pair<String, Rect>> {
            val insets = WindowInsets.Builder()
                .setInsets(WindowInsets.Type.ime(), Insets.of(0, 0, 0, height))
                .setInsets(WindowInsets.Type.navigationBars(), Insets.of(0, 0, 0, NAVIGATION_BAR))
                .setInsets(WindowInsets.Type.statusBars(), Insets.of(0, STATUS_BAR, 0, 0))
                .build()
            dispatch { dispatchWindowInsetsAnimationProgress(insets, listOf(step)) }
            return chips()
        }

        fun end() = dispatch { dispatchWindowInsetsAnimationEnd(step) }
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `nothing moves while the keyboard opens or closes`() {
        fun move(from: Int, to: Int): Set<List<Pair<String, Rect>>> {
            val movement = Movement()
            movement.start(to)
            val keys = mutableListOf<Float>()
            val shown = (0..4).map { step ->
                movement.chipsAt(from + (to - from) * step / 4).also { keys += screen.bounds(Tags.KEYS).top }
            }.toSet()
            assertTrue("the keys follow the keyboard: $keys", keys.distinct().size > 3)
            movement.end()
            return shown
        }
        screen.show(null, keyboard = 0)
        val many = chips()
        val few = move(from = 0, to = 260).single()
        assertTrue("${few.size} of ${many.size}", few.size < many.size)
        assertEquals(few, chips())
        assertEquals(few, move(from = 260, to = 0).single())
        assertEquals(many, chips())
    }

    /** Before Android 11, each new height has a movement of its own, and the next one does not end it. */
    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `the examples change once if the keyboard closes in two steps`() {
        screen.show(null, keyboard = 0)
        val many = chips()
        screen.keyboard = 260
        rule.waitForIdle()
        val few = chips()
        val (first, second) = List(2) { Movement() }
        first.start(200)
        val shown = mutableListOf(first.chipsAt(230))
        second.start(0)
        shown += second.chipsAt(180)
        first.end()
        listOf(150, 100, 60, 0).mapTo(shown) { second.chipsAt(it) }
        second.end()
        shown += chips()
        assertEquals(listOf(few, few), shown.take(2))
        assertEquals(setOf(few, many), shown.toSet())
    }

    @Test
    fun `the examples wait a moment for the keyboard`() {
        rule.mainClock.autoAdvance = false
        screen.show(ounces, keyboard = 0)
        rule.runOnIdle { screen.field.clearText() }
        rule.mainClock.advanceTimeBy(KEYBOARD_MILLIS / 2)
        rule.onNodeWithTag(Tags.EXAMPLE).assertDoesNotExist()
        rule.mainClock.advanceTimeBy(KEYBOARD_MILLIS)
        rule.onAllNodesWithTag(Tags.EXAMPLE).onFirst().assertExists()
    }

    private fun assertGone(field: Rect, keys: Rect) {
        listOf(Tags.EXAMPLE, Tags.EXPLANATION).forEach { rule.onNodeWithTag(it).assertDoesNotExist() }
        assertEquals(field, screen.bounds(Tags.FIELD))
        assertEquals(keys, screen.bounds(Tags.KEYS))
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `another height adds or removes examples, and exchanges none`() {
        fun shown() = chips().map { it.first }
        screen.show(null, keyboard = 0)
        val many = shown()
        screen.keyboard = 260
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
            .assert(isButton)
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
