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
import net.akazakov.unitcast.bindings.AnswerKind
import net.akazakov.unitcast.calculation.ShownAnswer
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

/** Its answers are numbers of 11 to 15 characters, most of them rounded. */
private const val LONG_NUMBERS = "2 speeds of light"

/** More than one line can hold. */
private const val TOO_LONG = "123,456,789,012,345,678,901,234,567,890.25"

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
            val name = text.drop(unit).takeWhile { it.isLetter() || it == '°' }.length.coerceAtLeast(1)
            val unitBoxes = (unit..<unit + name).map { layout.getBoundingBox(it) }
            val spans = layout.layoutInput.text.spanStyles
            fun colorAt(place: Int) = spans.lastOrNull { place in it.start..<it.end && it.item.color.isSpecified }
                ?.item?.color ?: layout.layoutInput.style.color
            Row(
                text,
                left + layout.getLineLeft(0),
                left + layout.getLineRight(0),
                left + if (isMirrored) boxes.maxOf { it.right } else boxes.minOf { it.left },
                left + if (isMirrored) boxes.minOf { it.left } else boxes.maxOf { it.right },
                left + if (isMirrored) unitBoxes.maxOf { it.right } else unitBoxes.minOf { it.left },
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
    fun `a main answer that is too long for its line makes the whole table smaller`() {
        val rows = rows(
            listOf(quantity("5", "a"), quantity("12", "b")),
            main = quantity("123,456,789,012,345,678.25", "kilobananas"),
        )
        assertEquals(EDGE, mainRow().start, 2f)
        assertIsSmaller(rows)
    }

    /** All numbers in the table end at one place, in texts that fit and are smaller than usual by the same factor. */
    private fun assertIsSmaller(rows: List<Row>, isMirrored: Boolean = false) {
        val main = mainRow(isMirrored)
        assertAligned(rows + main)
        assertTrue("${main.size}", main.size < 35f)
        rows.forEach { assertEquals(it.text, main.size / 36, it.size / 27, 0.01f) }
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
        val outside = ShownAnswer(AnswerKind.QUANTITY, "1,234", wide.unit, exact = root.exact)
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
    fun `short numbers end where a very long one ends`() {
        val short = listOf(quantity("5", "a"), quantity("12", "b"))
        val rows = rows(short + quantity("123,456,789,012,345,678.25", "c"))
        assertAligned(rows + mainRow())
        assertTrue(rows.all { it.size == 27f })
        assertEquals(EDGE, rows.last().start, 2f)
    }

    @Test
    fun `a number that does not fit into its line makes the whole table smaller`() =
        assertIsSmaller(rows(listOf(quantity("5", "a"), quantity("12", "b"), quantity(TOO_LONG, "c"))))

    @Test
    fun `only the row in the way leaves the column, if all of them then get considerably larger`() {
        val long = listOf(quantity("123,456,789,012,345,678.25", "c"), quantity("5", "a"))
        val rows = rows(long + wide + quantity("12", "b"))
        assertEquals(EDGE, rows.first().start, 2f)
        assertAligned(rows.drop(1) + mainRow())
        assertTrue(rows[1].end < EDGE + 30)
        assertEquals(setOf(27f), rows.map { it.size }.toSet())
        screen.assertNothingIsClipped()
    }

    /** The unit gets longer until the numbers no longer end at one place. */
    @Test
    @Config(qualifiers = "w411dp-h915dp-xxhdpi")
    fun `the numbers end at one place until texts would be a quarter larger without that`() {
        show(ounces.answers)
        val sizes = (10..33).map { length ->
            val answers = listOf(small, quantity("123,456,789,012", "a"), quantity("5", "z".repeat(length)))
            screen.state = screen.state.copy(result = Result("x", ounces.parsed, ounces.words, answers, null))
            rule.waitForIdle()
            val rows = rowsOf(Tags.OPTION)
            assertEquals(rows[0].size, rows[1].size, 0f)
            val isAligned = abs(rows[0].end - rows[1].end) < 1.5f
            assertEquals(3 * EDGE, rows[0].start, 3f)
            assertAligned(rows.drop(if (isAligned) 0 else 1) + mainRow())
            isAligned to rows[1].size
        }
        val (aligned, free) = sizes.partition { it.first }
        assertEquals(aligned + free, sizes)
        assertEquals(27f, aligned.first().second, 0f)
        assertEquals(27f / 1.25f, aligned.last().second, 1f)
        assertTrue("$sizes", aligned.all { it.second > 27f / 1.25f * 0.98f })
        assertEquals("$sizes", 27f, free.first().second, 0f)
    }

    /** Some numbers with their signs are a little longer than one half of the line, and the others a little shorter. */
    private fun assertSpeedsAreAligned(answers: List<ShownAnswer>, isMirrored: Boolean = false) {
        val rows = rows(answers.drop(1).take(5), isMirrored, main = answers.first())
        assertEquals(4, rows.size)
        assertAligned(rows + mainRow(isMirrored))
        val units = (rows + mainRow(isMirrored)).map { it.unit }
        // Less than one dp.
        assertEquals("$units", units.min(), units.max(), 2.5f)
        screen.assertNothingIsClipped()
    }

    @Test
    @Config(qualifiers = "w360dp-h915dp-xxhdpi")
    fun `on a narrow phone, long numbers of about one half of the line end at one place`() =
        assertSpeedsAreAligned(result(LONG_NUMBERS).answers)

    @Test
    @Config(qualifiers = "w360dp-h915dp-xxhdpi")
    fun `amounts of money of the same lengths do too`() = assertSpeedsAreAligned(money)

    private val money = result(LONG_NUMBERS).answers.zip(listOf("USD", "EUR", "JPY", "GBP", "CNY", "USD")) {
            speed,
            unit,
        ->
        quantity(speed.text.take(speed.numbers.first().end), unit, isRounded = speed.roundedAt != null)
    }

    @Test
    @Config(qualifiers = "ar-rEG-ldrtl-w360dp-h915dp-xxhdpi")
    fun `from right to left, they do so too`() = assertSpeedsAreAligned(money, isMirrored = true)

    @Test
    @Config(qualifiers = "w360dp-h915dp-xxhdpi", fontScale = 2f)
    fun `with a large font, the whole table gets smaller`() {
        val rows = rows(money.drop(1), main = money.first())
        assertTrue("${rows.size}", rows.size >= 2)
        assertAligned(rows + mainRow())
        assertEquals(1, rows.map { it.size }.toSet().size)
        assertTrue("${rows[0].size}", rows[0].size < 26f)
        screen.assertNothingIsClipped()
    }

    @Test
    fun `an amount is part of the table if it fits with its number in the column`() {
        val rows = rows(listOf(quantity("1,234", "a"), wide))
        assertAligned(rows)
        assertTrue("${rows.last().right}", rows.last().right - rows.last().end > (WIDTH - 2 * EDGE) / 2)
    }

    @Test
    fun `an amount that only just does not fit with its number in the column makes the whole table smaller`() =
        assertIsSmaller(rows(listOf(quantity("12,345,678", "a"), wide)))

    @Test
    fun `an amount that needs a much smaller table to fit starts at the edge`() {
        val rows = rows(listOf(quantity("123,456,789,012", "a"), wide))
        assertEquals(EDGE, rows.first().start, 2f)
        assertEquals(listOf(27f, 27f), rows.map { it.size })
        screen.assertNothingIsClipped()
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
