package net.akazakov.unitcast.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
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
import kotlin.math.abs

/** From the edge of the window to the text at the edge of a row. */
private const val EDGE = 24f
private const val WIDTH = 411

/** The main answer and those below it, on a phone. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "w411dp-h915dp-mdpi")
class AnswerTableTest {
    @get:Rule
    val rule = createComposeRule()
    private val screen = ScreenRobot(rule)

    /**
     * One row: its [text] from [left] to [right], where its first number [starts][start] and [ends][end], where its
     * [unit] starts, and the colours of both.
     */
    private class Row(
        val text: String,
        val left: Float,
        val right: Float,
        val start: Float,
        val end: Float,
        val unit: Float,
        val size: Float,
        val colors: List<Color>,
    )

    private val small = quantity("7", "z")

    private fun show(answers: List<ShownAnswer>) =
        screen.show(Result(ounces.text, ounces.parsed, ounces.words, answers, null), 340)

    private fun rows(answers: List<ShownAnswer>, isMirrored: Boolean = false, main: ShownAnswer = small): List<Row> {
        show(listOf(main) + answers)
        return rowsOf(Tags.OPTION, isMirrored)
    }

    private fun mainRow(isMirrored: Boolean = false): Row = rowsOf(Tags.ANSWER, isMirrored).first()

    private fun rowsOf(tag: String, isMirrored: Boolean = false): List<Row> {
        val texts = rule.onAllNodes(hasAnyAncestor(hasTestTag(tag)), useUnmergedTree = true)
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
            val unit = (last + 1..text.lastIndex).firstOrNull { text[it].isLetter() || text[it] == '°' } ?: last
            val unitBox = layout.getBoundingBox(unit)
            val spans = layout.layoutInput.text.spanStyles
            fun colorAt(place: Int) = spans.lastOrNull { place in it.start..<it.end && it.item.color.isSpecified }
                ?.item?.color ?: layout.layoutInput.style.color
            Row(
                text,
                left + layout.getLineLeft(0),
                left + layout.getLineRight(0),
                left + if (isMirrored) boxes.maxOf { it.right } else boxes.minOf { it.left },
                left + if (isMirrored) boxes.minOf { it.left } else boxes.maxOf { it.right },
                left + if (isMirrored) unitBox.right else unitBox.left,
                layout.layoutInput.style.fontSize.value,
                listOf(first, unit).map(::colorAt),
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
        assertEquals(EDGE, rows.minOf { it.left }, 2f)
    }

    /** The main [text] is the first row of the table: larger, but in the same columns and colours. */
    private fun assertMainIsInTable(text: String, isMirrored: Boolean = false) {
        val main = mainRow(isMirrored)
        val rows = rowsOf(Tags.OPTION, isMirrored)
        val row = rows.first { it.end != it.unit && it.end in main.end - 1.5f..main.end + 1.5f }
        assertEquals("$text and ${row.text}", row.unit, main.unit, 1.5f)
        assertEquals(text, row.colors, main.colors)
        assertEquals(text, 2, main.colors.toSet().size)
        assertEquals(text, 36f, main.size, 0f)
    }

    @Test
    fun `the main answer is the first row of the table`() {
        show(result("8 oz").answers)
        assertMainIsInTable("8 oz")
    }

    @Test
    fun `the same if its number is the widest or the shortest one`() {
        show(listOf(quantity("1,234.56", "a"), quantity("5", "b")))
        assertMainIsInTable("widest")
        assertEquals(EDGE, mainRow().start, 2f)
        screen.state = screen.state.copy(
            result = Result("x", ounces.parsed, ounces.words, listOf(small, quantity("1,234.56", "b")), null),
        )
        rule.waitForIdle()
        assertMainIsInTable("shortest")
        assertTrue(mainRow().start > EDGE + 30)
    }

    @Test
    fun `amounts in several units and temperatures follow the same rule`() {
        show(result("5 m").answers)
        assertMainIsInTable("5 m")
        listOf("176 cm in ft+in" to quantity("12.5", "a"), "30 C" to quantity("1,234", "a")).forEach { (text, other) ->
            val answers = result(text).answers.take(1) + other
            screen.state = screen.state.copy(result = Result(text, ounces.parsed, ounces.words, answers, null))
            rule.waitForIdle()
            assertMainIsInTable(text)
        }
    }

    /** The sign is separate from the number, so the vertical lines are the same with and without it. */
    private fun assertSignHangsBeforeNumber(isMirrored: Boolean = false) {
        val answers = listOf(
            quantity("3.79", "a", isRounded = true),
            quantity("1,234.56", "b", isRounded = true),
            quantity("1,234.56", "c"),
            quantity("5", "d", isRounded = true),
        )
        show(answers)
        val (main, rows) = mainRow(isMirrored) to rowsOf(Tags.OPTION, isMirrored)
        assertAligned(rows + main)
        (rows + main).forEach { assertEquals(it.text, rows[1].unit, it.unit, 1.5f) }
        assertEquals(listOf(true, false, true), rows.map { '≈' in it.text })
        val edge = if (isMirrored) WIDTH - EDGE else EDGE
        assertTrue("${rows.map { it.start }}", abs(rows[0].start - edge) > 5)
        // Each part of a text may begin at a whole pixel.
        assertEquals(rows[1].start, rows[0].start, 3.5f)
        assertEquals(edge, if (isMirrored) rows[0].right else rows[0].left, 2f)
        screen.assertNothingIsClipped()
    }

    @Test
    fun `the sign of a rounded number hangs before it, and the widest number leaves space for it`() =
        assertSignHangsBeforeNumber()

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun `from right to left, the sign hangs on the other side`() = assertSignHangsBeforeNumber(isMirrored = true)

    @Test
    fun `without rows below, the main answer starts at the edge`() {
        show(listOf(quantity("5", "a")))
        assertEquals(EDGE, mainRow().start, 2f)
    }

    @Test
    fun `a long main answer is a line of its own, and all of it is visible`() {
        val rows = rows(
            listOf(quantity("5", "a"), quantity("12", "b")),
            main = quantity("123,456,789,012,345,678.25", "kilobananas"),
        )
        assertEquals(EDGE, mainRow().start, 2f)
        assertTrue(rows.all { it.end < EDGE + 30 })
        screen.assertNothingIsClipped()
    }

    @Test
    fun `the exact form is only a number, which ends where its answer's number does`() = assertFormEndsWithNumber()

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w411dp-h915dp-mdpi")
    fun `from right to left, so does the exact form`() = assertFormEndsWithNumber(isMirrored = true)

    private fun assertFormEndsWithNumber(isMirrored: Boolean = false) {
        val queries = listOf("atan(1) in radians", "1 ft in yd", "-80 in / 12 in ft", "$3/gal per 8 oz in USD")
        val root = rootForm.answers.first()
        val outside = ShownAnswer(ShownAnswer.Kind.Quantity, "1,234", wide.unit, exact = root.exact)
        (queries.map { result(it).answers.first() } + root + outside).forEachIndexed { index, answer ->
            val answers = listOf(answer, quantity("1,234.567890123", "a"))
            if (index == 0) show(answers)
            screen.state = screen.state.copy(result = Result("x", ounces.parsed, ounces.words, answers, null))
            rule.waitForIdle()
            // From right to left, the number of an amount that is not in the column stays before its unit.
            val isTurned = isMirrored && mainRow().run { unit < end }
            val form = checkNotNull(answer.exact).number
            assertEquals(answer.text, mainRow(isTurned).end, endOfForm(form, isTurned), 1.5f)
        }
    }

    /** Where the exact form ends, which is this [number] and nothing else. */
    private fun endOfForm(number: String, isTurned: Boolean): Float {
        val text = rule.onNode(hasAnyAncestor(hasTestTag(Tags.ANSWER)) and hasText(number), true)
        val layouts = mutableListOf<TextLayoutResult>()
        text.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val (layout, left) = layouts.single() to text.fetchSemanticsNode().boundsInRoot.left
        return left + if (isTurned) layout.getLineLeft(0) else layout.getLineRight(0)
    }

    @Test
    @Config(qualifiers = "w1280dp-h800dp-land-mdpi")
    fun `in two columns, the main answer starts at the edge of its own`() {
        show(listOf(small, quantity("1,234.56", "b")))
        assertEquals(EDGE, mainRow().start, 2f)
        assertEquals(1, rowsOf(Tags.OPTION).size)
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
        assertTrue(rows.any { it.text == "≈5 ft 9.29 in" })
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
        assertMainIsInTable("mirrored", isMirrored = true)
        assertEquals(WIDTH - EDGE, rows.maxOf { it.start }, 2f)
    }
}
