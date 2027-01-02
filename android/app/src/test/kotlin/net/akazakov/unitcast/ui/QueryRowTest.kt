package net.akazakov.unitcast.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.toPixelMap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import net.akazakov.unitcast.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

private const val PHONE = "w411dp-h915dp-mdpi"
private const val WIDEST_COMPACT = "w599dp-h915dp-mdpi"
private const val NARROWEST_MEDIUM = "w600dp-h915dp-mdpi"
private const val LANDSCAPE = "w915dp-h411dp-land-mdpi"
private const val FOLDABLE = "w841dp-h701dp-land-mdpi"
private const val TABLET = "w1280dp-h800dp-land-mdpi"
private const val TABLET_PORTRAIT = "w800dp-h1280dp-mdpi"
private const val ARABIC = "ar-rEG-ldrtl"
private const val GERMAN = "de-rDE"
private const val SPANISH = "es-rES"
private const val KOREAN = "ko-rKR"
private const val JAPANESE = "ja-rJP"

/** A larger letter has more space before it, and the cursor has a width. */
private const val LETTER_SPACE = 3f

private val InMenu = listOf(R.string.more_options)
private val AsButtons = listOf(R.string.history, R.string.settings)

/**
 * The query begins where the lines below it do, and its buttons end at the edge of the window, above the icons of the
 * last column. Those for the other pages are there in every state.
 */
@RunWith(RobolectricTestRunner::class)
class QueryRowTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)
    private val language = text(R.string.language)
    private val isMirrored = language == "ar"
    private val window get() = rule.onAllNodes(isRoot()).onFirst()
    private val width get() = window.fetchSemanticsNode().boundsInRoot.width

    @Test
    @Config(qualifiers = PHONE)
    fun phone() = check(InMenu)

    @Test
    @Config(qualifiers = PHONE, fontScale = 2f)
    fun `phone, large font`() = check(InMenu)

    @Test
    @Config(qualifiers = "$KOREAN-$WIDEST_COMPACT")
    fun `widest compact window`() = check(InMenu)

    @Test
    @Config(qualifiers = NARROWEST_MEDIUM)
    fun `narrowest window with two buttons`() = check(AsButtons)

    @Test
    @Config(qualifiers = "$SPANISH-$LANDSCAPE")
    fun landscape() = check(AsButtons)

    @Test
    @Config(qualifiers = "$JAPANESE-$FOLDABLE")
    fun foldable() = check(AsButtons)

    @Test
    @Config(qualifiers = TABLET)
    fun tablet() = check(AsButtons)

    @Test
    @Config(qualifiers = "$GERMAN-$TABLET", fontScale = 2f)
    fun `tablet, large font`() = check(AsButtons)

    @Test
    @Config(qualifiers = TABLET_PORTRAIT)
    fun `tablet in portrait`() = check(AsButtons)

    @Test
    @Config(qualifiers = "$ARABIC-$PHONE")
    fun `mirrored phone`() = check(InMenu)

    @Test
    @Config(qualifiers = "$ARABIC-$PHONE", fontScale = 2f)
    fun `mirrored phone, large font`() = check(InMenu)

    @Test
    @Config(qualifiers = "$ARABIC-$LANDSCAPE")
    fun `mirrored landscape`() = check(AsButtons)

    @Test
    @Config(qualifiers = "$ARABIC-$FOLDABLE")
    fun `mirrored foldable`() = check(AsButtons)

    @Test
    @Config(qualifiers = "$ARABIC-$TABLET")
    fun `mirrored tablet`() = check(AsButtons)

    /** First the cursor alone, then a query. The buttons of the [pages] keep their places. */
    private fun check(pages: List<Int>) {
        screen.show(null)
        // The test tag of a paragraph comes before its padding.
        val paragraph = rule.onAllNodesWithTag(Tags.EXPLANATION).onFirst().fetchSemanticsNode().boundsInRoot
        checkStart(paragraph, startOf(paragraph) + SidePadding.value)
        val places = checkButtons(pages)

        val query = mapOf("ar" to "5 كم", "ja" to "5キロメートル", "ko" to "5 킬로미터")[language] ?: "5 km"
        rule.runOnIdle { screen.field.setTextAndPlaceCursorAtEnd(query) }
        screen.state = screen.state.copy(result = result(query, language = language))
        rule.waitForIdle()
        val parsed = screen.bounds(Tags.PARSED)
        checkStart(parsed, startOf(parsed))
        assertEquals("the buttons jump", places, checkButtons(listOf(R.string.clear) + pages).drop(1))

        // The icon of an answer is as far from the edge of its row as a button's icon is from its touch area.
        val lastColumn = (screen.options + screen.bounds(Tags.ANSWER)).maxOf(::endOf)
        assertEquals(lastColumn, endOf(places.last()), 0f)
    }

    /** The query aligns with the [line] below it, whose text has this [start]. */
    private fun checkStart(line: Rect, start: Float) {
        assertEquals(start, startOf(queryBounds()), 0f)
        listOf(screen.bounds(Tags.FIELD), line).forEach { assertEquals("$it", start, inkStartIn(it), LETTER_SPACE) }
    }

    /** The places of the buttons with these [names], which are in this order from the query to the edge. */
    private fun checkButtons(@StringRes names: List<Int>): List<Rect> {
        val texts = names.map(::text)
        val buttons = texts.map {
            rule.onNodeWithContentDescription(it).fetchSemanticsNode().touchBoundsInRoot
        }
        buttons.forEach { assertTrue("the touch area $it is too small", it.width >= 48 && it.height >= 48) }
        // Nothing is between the parts, so the query has all the room that the buttons leave.
        val parts = listOf(queryBounds()) + buttons
        parts.zipWithNext().forEach { (part, next) -> assertEquals(endOf(part), startOf(next), 0f) }
        assertEquals(width - Margin.value, endOf(buttons.last()), 0f)

        // TalkBack reads the field, and then its contents in this order.
        val inside = rule.onNodeWithTag(Tags.FIELD).fetchSemanticsNode().children
            .mapNotNull { it.config.getOrNull(SemanticsProperties.ContentDescription)?.single() }
        assertEquals(texts, inside)
        return buttons
    }

    private fun queryBounds(): Rect =
        rule.onNodeWithTag(Tags.QUERY, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot

    /** How far from the start of the window a part is, which is on the right in a mirrored layout. */
    private fun startOf(part: Rect): Float = if (isMirrored) width - part.right else part.left

    private fun endOf(part: Rect): Float = if (isMirrored) width - part.left else part.right

    /** Where the first pixel of a text in this [part] is. */
    private fun inkStartIn(part: Rect): Float {
        val pixels = window.captureToImage().toPixelMap()
        val rows = part.top.toInt()..<part.bottom.toInt()
        return (0..<pixels.width).first { distance ->
            val x = if (isMirrored) pixels.width - 1 - distance else distance
            rows.any { pixels[x, it] != pixels[if (isMirrored) pixels.width - 1 else 0, it] }
        }.toFloat()
    }

    private fun text(@StringRes id: Int): String = RuntimeEnvironment.getApplication().getString(id)
}
