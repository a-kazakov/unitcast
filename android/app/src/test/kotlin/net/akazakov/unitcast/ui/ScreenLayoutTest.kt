package net.akazakov.unitcast.ui

import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.toSize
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
private const val COMMON_LANDSCAPE = "w915dp-h411dp-land-mdpi"
private const val SPLIT_TOP = "w360dp-h310dp-mdpi"
private const val SPLIT_BOTTOM = "w360dp-h400dp-mdpi"
private const val TABLET = "w1280dp-h800dp-land-mdpi"
private const val TABLET_HALF = "w640dp-h800dp-mdpi"
private const val FOLDABLE = "w841dp-h701dp-land-mdpi"
private const val TABLET_PORTRAIT = "w800dp-h1280dp-mdpi"

private const val MENU_PADDING = 16

/** Nothing essential is ever clipped, and the number of options follows the height. */
@RunWith(RobolectricTestRunner::class)
class ScreenLayoutTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard open`() = check(options = 2, keyboard = 260)

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `small phone, keyboard closed`() = check(options = 7, keyboard = 0)

    @Test
    @Config(qualifiers = SMALL_PHONE, fontScale = 2f)
    fun `small phone, keyboard open, large font`() = check(options = 1, keyboard = 260)

    @Test
    @Config(qualifiers = SMALL_PHONE, fontScale = 2f)
    fun `small phone, keyboard closed, large font`() = check(options = 5, keyboard = 0)

    @Test
    @Config(qualifiers = PHONE)
    fun `phone, keyboard open`() = check(options = 7, keyboard = 310)

    @Test
    @Config(qualifiers = PHONE, fontScale = 2f)
    fun `phone, keyboard open, large font`() = check(options = 5, keyboard = 310)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard open`() = check(options = 0, keyboard = 200)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, keyboard closed`() = check(options = 2, keyboard = 0)

    @Test
    @Config(qualifiers = LANDSCAPE, fontScale = 2f)
    fun `landscape, keyboard open, large font`() = check(options = 0, keyboard = 200)

    @Test
    @Config(qualifiers = COMMON_LANDSCAPE)
    fun `common phone in landscape, keyboard open`() = check(options = 0, keyboard = 210)

    @Test
    @Config(qualifiers = SPLIT_TOP)
    fun `upper half of a split screen`() = check(options = 1, keyboard = 0)

    @Test
    @Config(qualifiers = SPLIT_TOP, fontScale = 2f)
    fun `upper half of a split screen, large font`() = check(options = 0, keyboard = 0)

    @Test
    @Config(qualifiers = SPLIT_BOTTOM)
    fun `lower half of a split screen, keyboard open`() = check(options = 0, keyboard = 230)

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi")
    fun `common phone, the row is above every keyboard`() = checkRow()

    @Test
    @Config(qualifiers = "w411dp-h915dp-mdpi", fontScale = 1.3f)
    fun `common phone, larger font, the row is above every keyboard`() = checkRow()

    @Test
    @Config(qualifiers = "w384dp-h832dp-mdpi")
    fun `narrower phone, the row is above every keyboard`() = checkRow()

    @Test
    @Config(qualifiers = "w360dp-h780dp-mdpi")
    fun `narrow phone, the row is above every keyboard`() = checkRow()

    @Test
    @Config(qualifiers = "w360dp-h780dp-mdpi", fontScale = 2f)
    fun `narrow phone, large font, the row is above every keyboard`() = checkRow()

    @Test
    @Config(qualifiers = COMMON_LANDSCAPE)
    fun `a window that has no width while the device turns`() {
        screen.show(crowded)
        listOf(0.dp, 1.dp, Margin, Margin * 2, Margin * 3, Margin * 6).forEach { width ->
            screen.width = width
            rule.waitForIdle()
        }
        screen.width = Dp.Unspecified
        rule.waitForIdle()
        screen.assertNothingIsClipped()
    }

    /** From a plain keyboard to a high one with a strip of suggestions. The answers give way, and never the row. */
    private fun checkRow() {
        screen.show(crowded)
        listOf(280, 300, 320, 340, 380, 420).forEach { height ->
            screen.keyboard = height
            rule.waitForIdle()
            screen.assertKeysAreAboveTheKeyboard()
            screen.assertNothingIsClipped()
        }
    }

    @Test
    @Config(qualifiers = SPLIT_BOTTOM)
    fun `lower half of a split screen, high keyboard`() {
        screen.show(crowded, keyboard = 230)
        // Down to 60 dp for the query between the status bar and the keyboard.
        listOf(250, 270, 290, 316).forEach { height ->
            screen.keyboard = height
            rule.waitForIdle()
            screen.assertNothingIsClipped()
        }
        rule.onNodeWithTag(Tags.KEYS).assertDoesNotExist()
        // A keyboard that slides in may cover everything for a moment.
        listOf(360, 376, 400, 230).forEach { height ->
            screen.keyboard = height
            rule.waitForIdle()
        }
        screen.assertNothingIsClipped()
        screen.assertKeysAreAboveTheKeyboard()
    }

    @Test
    @Config(qualifiers = TABLET)
    fun `tablet, keyboard open`() = check(options = 5, keyboard = 380)

    @Test
    @Config(qualifiers = TABLET)
    fun `tablet, keyboard closed`() = check(options = 12, keyboard = 0)

    @Test
    @Config(qualifiers = TABLET_PORTRAIT)
    fun `tablet in portrait, keyboard open`() = check(options = 13, keyboard = 380)

    @Test
    @Config(qualifiers = TABLET_HALF)
    fun `half of a tablet, keyboard open`() = check(options = 3, keyboard = 380)

    @Test
    @Config(qualifiers = FOLDABLE)
    fun `unfolded foldable, keyboard open`() = check(options = 4, keyboard = 330)

    @Test
    @Config(qualifiers = TABLET)
    fun `tablet, all units are visible at once`() {
        screen.show(null, keyboard = 380)
        val units = rule.onAllNodesWithTag(Tags.UNIT).fetchSemanticsNodes()
        assertEquals(unitsAt("").size, units.size)
        assertTrue(units.all { it.boundsInRoot.width == it.size.width.toFloat() })
        // The row is full, also before the app knows the user.
        val end = rule.onAllNodesWithTag(Tags.UNIT)[units.size - 1].fetchSemanticsNode().boundsInRoot.right
        assertTrue("the last unit ends at $end", end > 1280 * 0.85)
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `all units have the same distance`() {
        screen.show(null, keyboard = 310)
        val units = rule.onAllNodesWithTag(Tags.UNIT).fetchSemanticsNodes().take(6).map { it.boundsInRoot }
        assertEquals(setOf(6f), units.zipWithNext { left, right -> right.left - left.right }.toSet())
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `the options follow the keyboard and the field keeps the focus`() {
        screen.show(crowded)
        val counts = listOf(0, 200, 310, 450, 310, 0).map { height ->
            screen.keyboard = height
            rule.waitForIdle()
            rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
            screen.assertNothingIsClipped()
            screen.options.size
        }
        assertEquals(listOf(12, 9, 7, 4, 7, 12), counts)
    }

    @Test
    @Config(qualifiers = SMALL_PHONE)
    fun `the texts have their full size again when the keyboard is closed`() {
        val tags = listOf(Tags.PARSED, Tags.ANSWER)
        screen.show(long)
        val widths = tags.map(screen::lineWidthOf)
        screen.keyboard = 460
        rule.waitForIdle()
        tags.zip(widths).forEach { (tag, width) -> assertTrue(tag, screen.lineWidthOf(tag) < width) }
        screen.keyboard = 0
        rule.waitForIdle()
        assertEquals(widths, tags.map(screen::lineWidthOf))
    }

    @Test
    @Config(qualifiers = PHONE)
    fun `phone, readings`() = checkReadings(keyboard = 310)

    @Test
    @Config(qualifiers = SMALL_PHONE, fontScale = 2f)
    fun `small phone, readings, large font`() = checkReadings(keyboard = 260)

    @Test
    @Config(qualifiers = LANDSCAPE)
    fun `landscape, readings`() = checkReadings(keyboard = 200)

    @Test
    @Config(qualifiers = SPLIT_BOTTOM)
    fun `lower half of a split screen, readings`() = checkReadings(keyboard = 230)

    @Test
    @Config(qualifiers = TABLET)
    fun `tablet, readings`() = checkReadings(keyboard = 380)

    /** The menu starts at the word, all of it is on the screen, and the field keeps the focus and the keyboard. */
    private fun checkReadings(keyboard: Int) {
        screen.show(ounces, keyboard)
        val before = places()
        screen.openReadings()
        val parsed = screen.bounds(Tags.PARSED)
        val readings = rule.onAllNodesWithTag(Tags.READING).fetchSemanticsNodes()
        assertEquals(2, readings.size)
        val window = rule.onAllNodes(isRoot()).onFirst().fetchSemanticsNode().boundsInRoot
        readings.forEach { reading ->
            val place = Rect(reading.positionOnScreen, reading.size.toSize())
            assertTrue("$place is not at $parsed", place.left in parsed.left..parsed.right + MENU_PADDING)
            assertTrue("$place is outside of $window", place.top >= 0 && place.bottom <= window.bottom)
            assertTrue(place.right <= window.right)
        }
        rule.onNodeWithTag(Tags.FIELD).assertIsFocused()
        assertEquals("the layout jumps", before, places())
    }

    @Test
    fun `the arrangement depends on the window`() {
        assertEquals(Arrangement.Stacked, arrangementFor(360.dp, 640.dp))
        assertEquals(Arrangement.Stacked, arrangementFor(360.dp, 310.dp))
        assertEquals(Arrangement.SideBySide, arrangementFor(640.dp, 360.dp))
        assertEquals(Arrangement.Wide, arrangementFor(1280.dp, 800.dp))
    }

    /** Expects [options] for a query with more of them, and the same places for all queries. */
    private fun check(options: Int, keyboard: Int) {
        screen.show(crowded, keyboard)
        assertEquals(options, screen.options.size)
        screen.assertKeysAreAboveTheKeyboard()
        val places = places()
        listOf(crowded, ounces, francs, long, moment, rootForm).forEach { result ->
            screen.state = ScreenState(
                result,
                history = earlier,
                units = unitsAt(result.text),
                languages = listOf("en"),
            )
            rule.waitForIdle()
            screen.assertNothingIsClipped()
            assertEquals(minOf(options, result.answers.size - 1), screen.options.size)
            assertEquals("the layout jumps", places, places())
        }
    }

    private fun places() = listOf(Tags.FIELD, Tags.ANSWER).map(screen::bounds)
}
