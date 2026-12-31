package net.akazakov.unitcast.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import net.akazakov.unitcast.engine.ShownAnswer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** From the edge of the window to the text at the edge of a row. */
private const val EDGE = 24f
private const val WIDTH = 411

/** The answers below the main one, on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-mdpi")
class AnswerTableTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    /** One row: its [text] from [left] to [right], and where its first number [starts][start] and [ends][end]. */
    private class Row(
        val text: String,
        val left: Float,
        val right: Float,
        val start: Float,
        val end: Float,
        val size: Float,
    )

    private fun rows(answers: List<ShownAnswer>, isMirrored: Boolean = false): List<Row> {
        val main = ounces.answers.first()
        screen.show(Result(ounces.text, ounces.parsed, ounces.words, listOf(main) + answers, null), 340)
        val texts = rule.onAllNodes(hasAnyAncestor(hasTestTag(Tags.OPTION)), useUnmergedTree = true)
        val nodes = texts.fetchSemanticsNodes()
        // The answers, without the notes next to them.
        return nodes.indices.filter { index ->
            nodes[index].config.getOrNull(SemanticsProperties.Text).orEmpty().any { text -> text.any(Char::isDigit) }
        }.map { index ->
            val layouts = mutableListOf<TextLayoutResult>()
            texts[index].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
            val layout = layouts.single()
            val text = layout.layoutInput.text.text
            val first = text.indexOfFirst { it.isDigit() || it == '−' }
            val last = first + text.drop(first).takeWhile { it.isDigit() || it in "−.," }.length - 1
            val boxes = (first..last).map { layout.getBoundingBox(it) }
            val left = nodes[index].boundsInRoot.left
            Row(
                text,
                left + layout.getLineLeft(0),
                left + layout.getLineRight(0),
                left + if (isMirrored) boxes.maxOf { it.right } else boxes.minOf { it.left },
                left + if (isMirrored) boxes.minOf { it.left } else boxes.maxOf { it.right },
                layout.layoutInput.style.fontSize.value,
            )
        }
    }

    /** After its first number, more than one half of the line, but less than what a short column leaves of it. */
    private val wide = quantity("5", "footlongs + 9.29 inchlongs, or so")

    private fun assertAligned(rows: List<Row>) =
        assertEquals("${rows.map { it.text to it.end }}", 0f, rows.maxOf { it.end } - rows.minOf { it.end }, 1.5f)

    @Test
    fun `the numbers end at the same place, and the widest one starts at the edge`() {
        val rows = rows(ounces.answers.drop(1).take(5))
        assertAligned(rows)
        assertEquals(EDGE, rows.minOf { it.start }, 2f)
    }

    @Test
    fun `short numbers stay close to the edge`() {
        val rows = rows(listOf(quantity("5", "a"), quantity("12", "b")))
        assertAligned(rows)
        assertTrue(rows.maxOf { it.end } < EDGE + 30)
    }

    @Test
    fun `an amount in several units has its first number in the column`() {
        val rows = rows(result("176 cm").answers.drop(1).take(5))
        assertTrue(rows.any { it.text == "5 ft 9.29 in" })
        assertAligned(rows)
    }

    @Test
    fun `a very long number gets its own line and changes nothing for the others`() {
        val short = listOf(quantity("5", "a"), quantity("12", "b"))
        val rows = rows(short + quantity("123,456,789,012,345,678.25", "c"))
        assertAligned(rows.take(2))
        assertTrue(rows.take(2).all { it.end < EDGE + 30 && it.size == 27f })
        assertEquals(EDGE, rows.last().start, 2f)
        assertTrue("${rows.last().right}", rows.last().right < WIDTH - EDGE - 20)
    }

    @Test
    fun `an amount is part of the table if it fits with its number in the column`() {
        val rows = rows(listOf(quantity("1,234", "a"), wide))
        assertAligned(rows)
        assertTrue("${rows.last().right}", rows.last().right - rows.last().end > (WIDTH - 2 * EDGE) / 2)
    }

    @Test
    fun `an amount that does not fit with its number in the column starts at the edge`() {
        val rows = rows(listOf(quantity("123,456,789,012", "a"), wide))
        assertEquals(EDGE, rows.last().start, 2f)
    }

    @Test
    fun `an answer that is not an amount starts at the edge`() {
        val answers = listOf("jan 5", "e^(i*pi)", "(3 + 4i) * 2", "3 pm Tokyo")
            .flatMap { result(it).answers }.filter { it.numbers.isEmpty() }.take(4)
        assertEquals(4, answers.size)
        val rows = rows(answers + quantity("123,456", "a"))
        rows.forEach { assertEquals(it.text, EDGE, it.left, 2f) }
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun `from right to left, the table is a mirror image, whatever letters the units are written in`() {
        val answers = listOf(quantity("5", "كم"), quantity("12.25", "km"), quantity("−1,234", "°C"))
        val rows = rows(answers, isMirrored = true)
        assertAligned(rows)
        assertEquals(WIDTH - EDGE, rows.maxOf { it.start }, 2f)
    }
}
