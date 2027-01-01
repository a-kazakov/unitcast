package net.akazakov.unitcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.ui.theme.inPosterFont

/** A style that is made smaller to fit gets this much smaller still, because sizes are rounded. */
private const val ROUNDING = 0.99f

/** A keyboard that slides in may leave no height at all for a moment. */
private const val SMALLEST_SIZE = 0.2f

/** To measure a character without the rounding to whole pixels. */
private val LARGE = 200.sp

/** One text of a table in its [style], and how far from the edge it [starts][start]. */
internal class AnswerLine(val text: AnnotatedString, val style: TextStyle, val start: Dp)

/** The main answer with its exact form, if it has one, and the other answers, which are the rows below it. */
internal class AnswerTable(val main: AnswerLine?, val exact: AnswerLine?, val rows: List<AnswerLine>)

/**
 * The main [answer], which is the first row of a table. One line of it has this [height] and this [width], and its
 * exact form is as wide and has the height [exactHeight].
 */
internal data class MainRow(val answer: ShownAnswer, val height: Dp, val exactHeight: Dp, val width: Dp)

/**
 * The [main] answer and the [others] below each other as a table: the first number of each amount ends where the
 * others end, and its unit follows. An answer that is no amount starts at the edge.
 *
 * The column is as wide as the widest number of the table. An amount that does not fit into its line, which has this
 * [width], with its number in the column is a line of its own, which starts at the edge. So is one whose number takes
 * more than one half of the line, so a very long number changes nothing for the others.
 */
@Composable
internal fun answerTable(main: MainRow?, others: List<ShownAnswer>, width: Dp): AnswerTable {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val type = MaterialTheme.typography
    val colors = MaterialTheme.colorScheme
    val isMirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(measurer, density, type, colors, isMirrored, main, others, width) {
        fun styleOf(style: TextStyle, numbers: TextStyle = style) = AmountStyle(
            style.copy(colors.primary),
            numbers.fontWeight,
            colors.onSurface,
            targetColor = colors.onSurfaceVariant,
            signColor = colors.outline,
        )

        val row = styleOf(type.headlineSmall, type.headlineSmallEmphasized)
        val form = styleOf(type.titleMedium)
        with(TableMeasurer(measurer, density, isMirrored)) {
            val first = main?.let { mainCell(it, styleOf(type.displaySmallEmphasized), row) }
            val rows = others.map { Cell(it, row, width) }
            val amounts = (listOfNotNull(first) + rows).filter { it.isAmount }
            val column = columnOf(amounts.filter { it.number <= it.line / 2 || amounts.size == 1 })
            AnswerTable(
                first?.let { lineOf(it, column) },
                first?.let { exactLine(main, it, column, form, row) },
                rows.map { lineOf(it, column) },
            )
        }
    }
}

private class TableMeasurer(
    private val measurer: TextMeasurer,
    private val density: Density,
    private val isMirrored: Boolean,
) {
    private fun sizeOf(text: AnnotatedString, style: TextStyle): IntSize {
        val line = style.copy(lineHeight = (style.lineHeight.value / style.fontSize.value).em)
        return measurer.measure(text.inPosterFont(), line, softWrap = false).size
    }

    /** An [answer] in this [style], in a line of this [width]. */
    inner class Cell(val answer: ShownAnswer, val style: AmountStyle, width: Dp) {
        /** The width of a whole line may differ from that of its parts by the rounding. */
        val line: Float = with(density) { (width - 2.dp).toPx() }

        private val amount = amountText(answer, style)

        /** Whether it starts with a number before a unit, which can stand in a column. */
        val isAmount: Boolean = answer.numbers.firstOrNull()?.start == 0

        /** The width of this number with the sign before it, or of the whole answer if it is no amount. */
        val number: Int = with(amount) { sizeOf(text.subSequence(0, end), style.text).width }
        val rest: Int = with(amount) { sizeOf(text.subSequence(end, text.length), style.text).width }

        fun fitsInto(column: Int): Boolean = isAmount && number <= column && column + rest <= line
    }

    /** The width of the widest number, without the [cells] that do not fit into their lines next to such a column. */
    tailrec fun columnOf(cells: List<Cell>): Int {
        val column = cells.maxOfOrNull { it.number } ?: 0
        val fitting = cells.filter { it.fitsInto(column) }
        return if (fitting.size == cells.size) column else columnOf(fitting)
    }

    fun lineOf(cell: Cell, column: Int): AnswerLine {
        val isInColumn = cell.fitsInto(column)
        val text = amountText(cell.answer, cell.style, isMirrored && (isInColumn || !cell.isAmount)).text
        return AnswerLine(text, cell.style.text, startOf(if (isInColumn) column - cell.number else 0))
    }

    /**
     * The main answer in its [style], or a smaller one if its line is too low. If it has an exact form, it is one line,
     * so it has to fit into the width too. The space after its number is as wide as in every other [row].
     */
    fun mainCell(main: MainRow, style: AmountStyle, row: AmountStyle): Cell {
        val width = if (main.answer.exact == null) Dp.Infinity else main.width
        val text = amountText(main.answer, style).text
        return Cell(main.answer, style.fitting(text, main.height, width, row), main.width)
    }

    /** The exact form below the [main] answer. Its number ends where the one of the [answer] ends. */
    fun exactLine(main: MainRow, answer: Cell, column: Int, style: AmountStyle, row: AmountStyle): AnswerLine? {
        val exact = main.answer.exact ?: return null
        // A sign that is not in the poster font, such as π, makes the line higher.
        val own = style.fitting(exactText(exact, style), main.exactHeight, main.width, row)
        val text = exactText(exact, own)
        val number = sizeOf(text, own.text).width
        val start = when {
            answer.fitsInto(column) -> column - number

            // From right to left, such an amount is no mirror image, so its unit is between the number and the edge.
            isMirrored && answer.isAmount -> answer.rest

            else -> answer.number - number
        }
        return AnswerLine(text, own.text, startOf(maxOf(0, start)))
    }

    /** This style for one [line], so small that it fits into the [height] and the [width]. */
    private fun AmountStyle.fitting(line: AnnotatedString, height: Dp, width: Dp, row: AmountStyle): AmountStyle {
        val size = sizeOf(line, text)
        val share = with(density) { minOf(height.toPx() / size.height, (width - 2.dp).toPx() / size.width) }
        val own = if (share >= 1f) text else text.scaledBy(maxOf(SMALLEST_SIZE, share * ROUNDING))
        return copy(text = own, gap = gapOf(row, own))
    }

    private fun startOf(pixels: Int): Dp = with(density) { pixels.toDp() }

    /** What a [text] needs besides its space to have the same gap after the number as the [row]. */
    private fun gapOf(row: AmountStyle, text: TextStyle): Float {
        val ratio = with(density) { row.text.fontSize.toPx() / text.fontSize.toPx() }
        return (spaceOf(row.text) + row.gap) * ratio - spaceOf(text)
    }

    /** The width of a space in em. */
    private fun spaceOf(style: TextStyle): Float {
        val large = style.copy(fontSize = LARGE, lineHeight = LARGE)
        val (wide, narrow) = listOf("0 0", "00").map { sizeOf(AnnotatedString(it), large).width }
        return (wide - narrow) / with(density) { LARGE.toPx() }
    }

    private fun TextStyle.scaledBy(factor: Float): TextStyle {
        val size = with(density) { (fontSize.toPx() * factor).toSp() }
        return copy(fontSize = size, lineHeight = (size.value * lineHeight.value / fontSize.value).sp)
    }
}
