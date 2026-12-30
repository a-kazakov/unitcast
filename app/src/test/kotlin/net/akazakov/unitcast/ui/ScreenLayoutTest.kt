package net.akazakov.unitcast.ui

import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

private const val SMALL_PHONE = "w360dp-h640dp-mdpi"
private const val PHONE = "w412dp-h915dp-mdpi"
private const val LANDSCAPE = "w640dp-h360dp-land-mdpi"
private const val SPLIT_TOP = "w360dp-h310dp-mdpi"
private const val SPLIT_BOTTOM = "w360dp-h400dp-mdpi"
private const val TABLET = "w1280dp-h800dp-land-mdpi"
private const val TABLET_PORTRAIT = "w800dp-h1280dp-mdpi"

/** Nothing essential is ever clipped, and the number of options follows the height. */
@RunWith(RobolectricTestRunner::class)
class ScreenLayoutTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard open`() = check(options = 3, keyboard = 260, hasKeys = false)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard closed`() = check(options = 7, keyboard = 0)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard open, large font`() = check(options = 2, keyboard = 260, fontScale = 2f, hasKeys = false)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard closed, large font`() = check(options = 6, keyboard = 0, fontScale = 2f)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone, keyboard open`() = check(options = 6, keyboard = 310)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone, keyboard open, large font`() = check(options = 5, keyboard = 310, fontScale = 2f)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard open`() = check(options = 2, keyboard = 200, hasKeys = false)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard closed`() = check(options = 6, keyboard = 0, hasKeys = false)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard open, large font`() = check(options = 2, keyboard = 200, fontScale = 2f, hasKeys = false)

    @Test
    @Config(qualifiers = SPLIT_TOP)
    fun `upper half of a split screen`() = check(options = 1, keyboard = 0, hasKeys = false)

    @Test
    @Config(qualifiers = SPLIT_TOP)
    fun `upper half of a split screen, large font`() = check(options = 1, keyboard = 0, fontScale = 2f, hasKeys = false)

    @Test
    @Config(qualifiers = SPLIT_BOTTOM)
    fun `lower half of a split screen, keyboard open`() = check(options = 0, keyboard = 230, hasKeys = false)

    @Test
    @Config(qualifiers = TABLET)
    fun `tablet, keyboard open`() = check(options = 4, keyboard = 380, hasKeys = false)

    @Test
    @Config(qualifiers = TABLET)
    fun `tablet, keyboard closed`() = check(options = 10, keyboard = 0)

    @Test
    @Config(qualifiers = TABLET_PORTRAIT)
    fun `tablet in portrait, keyboard open`() = check(options = 10, keyboard = 380)

    @Test
    @Config(qualifiers = PHONE)
    fun `the options follow the keyboard and the field keeps the focus`() {
        screen.show(ounces)
        val counts = listOf(0, 200, 310, 450, 310, 0).map { height ->
            screen.keyboard = height
            rule.waitForIdle()
            rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
            screen.assertNothingIsClipped()
            screen.options.size
        }
        assertEquals(listOf(10, 9, 6, 5, 6, 10), counts)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the history follows when the answers leave room`() {
        screen.show(moment, keyboard = 310)
        val rows = rule.onAllNodesWithTag(Tags.HISTORY).fetchSemanticsNodes()
        assertTrue(rows.size >= 2)
        assertTrue(rows.first().boundsInRoot.top >= screen.options.last().bottom)
    }

    @Test
    fun `the arrangement depends on the window`() {
        assertEquals(Arrangement.Stacked, arrangementFor(360.dp, 640.dp))
        assertEquals(Arrangement.Stacked, arrangementFor(360.dp, 310.dp))
        assertEquals(Arrangement.SideBySide, arrangementFor(640.dp, 360.dp))
        assertEquals(Arrangement.Wide, arrangementFor(1280.dp, 800.dp))
    }

    /** Expects [options] for a query with ten of them, and the same places for all queries. */
    private fun check(options: Int, keyboard: Int, fontScale: Float = 1f, hasKeys: Boolean = true) {
        screen.show(ounces, keyboard, fontScale)
        assertEquals(options, screen.options.size)
        assertEquals(if (hasKeys) 1 else 0, rule.onAllNodesWithTag(Tags.KEYS).fetchSemanticsNodes().size)
        val places = places()
        listOf(ounces, francs, long, moment).forEach { result ->
            screen.state = ScreenState(result, history = earlier)
            rule.waitForIdle()
            screen.assertNothingIsClipped()
            assertEquals(minOf(options, result.answers.size - 1), screen.options.size)
            assertEquals("the layout jumps", places, places())
        }
    }

    private fun places() = listOf(Tags.FIELD, Tags.ANSWER).map(screen::bounds)
}
