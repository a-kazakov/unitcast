package net.akazakov.unitcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.calculation.ShownAnswer
import net.akazakov.unitcast.ui.theme.inPosterFont

/** A style that is made smaller to fit gets this much smaller still, because sizes are rounded. */
private const val ROUNDING = 0.99f

/** A keyboard that slides in may leave no height at all for a moment. */
private const val SMALLEST_SIZE = 0.2f

/** The numbers of a table stop ending at one place only if all of its texts can then be this many times as large. */
private const val CONSIDERABLY_LARGER = 1.25f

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
 * The column is as wide as the widest number of the table. If an amount does not fit into its line, which has this
 * [width], with its number in the column, all of them get smaller together. Only if they could be considerably larger
 * without a common column, those that are in the way leave it and start at the edge.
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
            val isTable = (listOfNotNull(main?.answer) + others).count { it.isAmount } > 1
            val first = main?.let { mainCell(it, styleOf(type.displaySmallEmphasized), row, isTable) }
            val cells = listOfNotNull(first) + others.map { Cell(it, row, width) }
            val size = if (isTable) commonSize(cells.filter { it.answer.isAmount }) else 1f
            val sized = cells.map { if (it.answer.isAmount) it.scaledBy(size) else it }
            val column = columnOf(sized.filter { it.answer.isAmount })
            val lines = sized.map { lineOf(it, column) }
            val exact = main?.let { exactLine(it, sized.first(), column, form.scaledBy(size), row) }
            if (main == null) AnswerTable(null, null, lines) else AnswerTable(lines.first(), exact, lines.drop(1))
        }
    }
}

/** Whether it starts with a number before a unit, which can stand in a column. */
private val ShownAnswer.isAmount: Boolean get() = numbers.firstOrNull()?.start == 0

/**
 * The common size of the [amounts] of a table, as a factor of at most 1: the largest one with which all of them fit
 * into their lines with their numbers in one column. If it is considerably larger without the column, it is the
 * one without it.
 */
private fun commonSize(amounts: List<TableMeasurer.Cell>): Float {
    val (aligned, free) = listOf(true, false).map { shareOf(amounts, it) }
    val isAligned = free < aligned * CONSIDERABLY_LARGER
    var size = if (isAligned) aligned else free
    // The width of a character may be rounded to whole pixels, so a text shrinks a little less than its font.
    while (size > SMALLEST_SIZE && shareOf(amounts.map { it.scaledBy(size) }, isAligned) < 1f) size *= ROUNDING
    return maxOf(SMALLEST_SIZE, size)
}

/** How much of their size the [amounts] keep to fit into their lines, in one column if it [is aligned][isAligned]. */
private fun shareOf(amounts: List<TableMeasurer.Cell>, isAligned: Boolean): Float {
    val column = if (isAligned) amounts.maxOf { it.number } else 0f
    return minOf(1f, amounts.minOf { it.line / (maxOf(column, it.number) + it.rest) })
}

private class TableMeasurer(
    private val measurer: TextMeasurer,
    private val density: Density,
    private val isMirrored: Boolean,
) {
    /** The size of a [text] in one line, without the rounding of its width to whole pixels. */
    private fun sizeOf(text: AnnotatedString, style: TextStyle): Size {
        val line = style.copy(lineHeight = (style.lineHeight.value / style.fontSize.value).em)
        val layout = measurer.measure(text.inPosterFont(), line, softWrap = false)
        return Size(layout.getLineRight(0) - layout.getLineLeft(0), layout.size.height.toFloat())
    }

    /** An [answer] in this [style], in a line of this [width]. The space after its number is as wide as in a [row]. */
    inner class Cell(
        val answer: ShownAnswer,
        val style: AmountStyle,
        private val width: Dp,
        private val row: AmountStyle = style,
    ) {
        /** The width of a whole line may differ from that of its parts by the rounding. */
        val line: Float = with(density) { (width - 2.dp).toPx() }

        private val amount = amountText(answer, style)

        /** The width of this number with the sign before it, or of the whole answer if it is no amount. */
        val number: Float = with(amount) { sizeOf(text.subSequence(0, end), style.text).width }
        val rest: Float = with(amount) { sizeOf(text.subSequence(end, text.length), style.text).width }

        fun fitsInto(column: Float): Boolean = answer.isAmount && number <= column && column + rest <= line

        fun scaledBy(size: Float): Cell = when (size) {
            1f -> this

            else -> {
                val (own, others) = style.scaledBy(size) to row.scaledBy(size)
                Cell(answer, own.copy(gap = gapOf(others, own.text)), width, others)
            }
        }
    }

    /** The width of the column that most of the [amounts] fit into, or the narrowest one of several such widths. */
    fun columnOf(amounts: List<Cell>): Float =
        amounts.map { it.number }.sorted().maxByOrNull { column -> amounts.count { it.fitsInto(column) } } ?: 0f

    fun lineOf(cell: Cell, column: Float): AnswerLine {
        val isInColumn = cell.fitsInto(column)
        val text = amountText(cell.answer, cell.style, isMirrored && (isInColumn || !cell.answer.isAmount)).text
        return AnswerLine(text, cell.style.text, startOf(if (isInColumn) column - cell.number else 0f))
    }

    /**
     * The main answer in its [style], or a smaller one if its line is too low. If it has an exact form, it is one line,
     * so it has to fit into the width too; an amount of a [table][isTable] gets its width with the others. The space
     * after its number is as wide as in every other [row].
     */
    fun mainCell(main: MainRow, style: AmountStyle, row: AmountStyle, isTable: Boolean): Cell {
        val isFree = main.answer.exact == null || (isTable && main.answer.isAmount)
        val width = if (isFree) Dp.Infinity else main.width
        val text = amountText(main.answer, style).text
        return Cell(main.answer, style.fitting(text, main.height, width, row), main.width, row)
    }

    /** The exact form below the [main] answer. Its number ends where the one of this [cell] ends. */
    fun exactLine(main: MainRow, cell: Cell, column: Float, style: AmountStyle, row: AmountStyle): AnswerLine? {
        val exact = main.answer.exact ?: return null
        // A sign that is not in the poster font, such as π, makes the line higher.
        val own = style.fitting(exactText(exact, style), main.exactHeight, main.width, row)
        val text = exactText(exact, own)
        val number = sizeOf(text, own.text).width
        val start = when {
            cell.fitsInto(column) -> column - number

            // From right to left, such an amount is no mirror image, so its unit is between the number and the edge.
            isMirrored && cell.answer.isAmount -> cell.rest

            else -> cell.number - number
        }
        return AnswerLine(text, own.text, startOf(maxOf(0f, start)))
    }

    /** This style for one [line], so small that it fits into the [height] and the [width]. */
    private fun AmountStyle.fitting(line: AnnotatedString, height: Dp, width: Dp, row: AmountStyle): AmountStyle {
        val size = sizeOf(line, text)
        val share = with(density) { minOf(height.toPx() / size.height, (width - 2.dp).toPx() / size.width) }
        val own = if (share >= 1f) text else text.scaledBy(maxOf(SMALLEST_SIZE, share * ROUNDING))
        return copy(text = own, gap = gapOf(row, own))
    }

    fun AmountStyle.scaledBy(size: Float): AmountStyle = copy(text = text.scaledBy(size))

    private fun startOf(pixels: Float): Dp = with(density) { pixels.toDp() }

    /** What a [text] needs besides its space to have the same gap after the number as the [row]. */
    private fun gapOf(row: AmountStyle, text: TextStyle): Float {
        val ratio = with(density) { row.text.fontSize.toPx() / text.fontSize.toPx() }
        return (spaceOf(row.text) + row.gap) * ratio - spaceOf(text)
    }

    /** The width of a space in em. It depends on the size, because it may be rounded to whole pixels. */
    private fun spaceOf(style: TextStyle): Float {
        val (wide, narrow) = listOf("0 0", "00").map { sizeOf(AnnotatedString(it), style).width }
        return (wide - narrow) / with(density) { style.fontSize.toPx() }
    }

    private fun TextStyle.scaledBy(factor: Float): TextStyle {
        val size = with(density) { (fontSize.toPx() * factor).toSp() }
        return copy(fontSize = size, lineHeight = (size.value * lineHeight.value / fontSize.value).sp)
    }
}
