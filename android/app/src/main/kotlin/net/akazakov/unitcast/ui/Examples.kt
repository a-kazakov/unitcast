package net.akazakov.unitcast.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.SuggestionChipDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.ui.theme.inPosterFont
import kotlin.math.ceil
import kotlin.math.roundToInt

/** The explanation is there only above at least this many rows of queries, or above all of them. */
private const val FEWEST_ROWS = 2

private val LowestChip = 34.dp
private val ChipSide = 11.dp

/** Above and below the text. It only counts if the text makes the chip higher. */
private val ChipEdge = 3.dp
private val BetweenChips = 7.dp
private val BetweenRows = 11.dp

/** The round end of a chip stands a little before the texts above it. */
private val ChipStart = SidePadding - 3.dp

private val AboveTitle = 8.dp
private val BelowExplanation = 6.dp

/** A text that is too wide for the screen shrinks to this part of its size before it takes two lines. */
private const val SMALLEST_IN_ONE_LINE = 0.8f

/** In sp. */
private const val SMALLEST_SIZE = 6f
private const val SIZE_STEP = 0.5f

/**
 * What the app does, and as many of the [examples] as fit in whole rows, the first ones, in the order of their groups.
 * The first ones have one of each group, so no group has two while another one has none.
 */
@Composable
internal fun Examples(examples: List<Example>, onClick: (String) -> Unit, modifier: Modifier = Modifier) {
    BoxWithConstraints(modifier) {
        val type = MaterialTheme.typography
        val colors = MaterialTheme.colorScheme
        val title = stringResource(R.string.just_type_it).inPosterFont()
        val titleStyle = type.headlineMediumEmphasized.copy(colors.onSurface)
        val line = stringResource(R.string.what_to_type).inPosterFont()
        val lineStyle = type.titleMedium.copy(colors.onSurfaceVariant)
        val explanation =
            AboveTitle + heightOf(title, titleStyle, maxWidth) + heightOf(line, lineStyle, maxWidth) + BelowExplanation

        // A cell has half of the gaps around its chip, so the first one starts before it.
        val start = ChipStart - BetweenChips / 2
        val style = type.titleSmallEmphasized
        val rowWidth = maxOf(0.dp, maxWidth - start)
        val cells = cellsOf(examples, style, rowWidth)
        val space = with(LocalDensity.current) { IntSize(rowWidth.roundToPx(), maxHeight.toPx().toInt()) }
        val explanationHeight = with(LocalDensity.current) { ceil(explanation.toPx()).toInt() }
        val below = cells.fittingInto(IntSize(space.width, space.height - explanationHeight))
        val isExplained = below.size == cells.size || below.rowsIn(space.width).size >= FEWEST_ROWS
        val shown = if (isExplained) below else cells.fittingInto(space)
        Column {
            if (isExplained) {
                val sides = Modifier.testTag(Tags.EXPLANATION).padding(horizontal = SidePadding)
                Text(title, Modifier.padding(top = AboveTitle).then(sides).semantics { heading() }, style = titleStyle)
                Text(line, Modifier.padding(bottom = BelowExplanation).then(sides), style = lineStyle)
            }
            FlowRow(Modifier.padding(start = start), itemVerticalAlignment = Alignment.CenterVertically) {
                shown.forEach { cell -> ExampleChip(cell) { onClick(cell.example.query) } }
            }
        }
    }
}

/** The height of a whole [paragraph] in this [style]. */
@Composable
private fun heightOf(paragraph: AnnotatedString, style: TextStyle, width: Dp): Dp = with(LocalDensity.current) {
    val lineWidth = maxOf(0, (width - SidePadding * 2).roundToPx())
    val text = rememberTextMeasurer().measure(paragraph, style, constraints = Constraints(maxWidth = lineWidth))
    text.size.height.toDp()
}

/** The height of a cell with one line in this [style]. */
@Composable
private fun lowestCell(style: TextStyle): Dp =
    with(LocalDensity.current) { maxOf(LowestChip, style.lineHeight.toDp() + ChipEdge * 2) + BetweenRows }

/**
 * An example with its [text] as the chip shows it, in a [style] in which it fits, and [lowered] by some pixels. The
 * [size] includes half of the gaps around the chip.
 */
private class Cell(
    val example: Example,
    val text: AnnotatedString,
    val style: TextStyle,
    val lowered: Int,
    val size: IntSize,
)

/** The cells of all [examples] for rows with this [width]. They do not depend on the height. */
@Composable
private fun cellsOf(examples: List<Example>, style: TextStyle, width: Dp): List<Cell> {
    val leftToRight = style.directedAs("")
    val rightToLeft = style.directedAs("\u05d0")
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val lowest = lowestCell(style)
    return remember(examples, leftToRight, rightToLeft, width, density, measurer) {
        with(density) {
            val sides = ChipSide.roundToPx() * 2 + BetweenChips.roundToPx()
            val edges = ChipEdge.roundToPx() * 2 + BetweenRows.roundToPx()
            examples.map { example ->
                val text = ShownText(example.query).text.inPosterFont()
                val direction = if (text.isRightToLeft()) rightToLeft else leftToRight
                val layout = measurer.fit(text, direction, maxOf(0, width.roundToPx() - sides))
                val height = maxOf(lowest.roundToPx(), layout.size.height + edges)
                val fitting = layout.layoutInput.style
                // A word in another font makes the line higher. All texts of a row stand on one line nevertheless.
                val base = if (layout.lineCount > 1) layout else measurer.measure("0", fitting)
                val lowered = base.baseBelowMiddle() - layout.baseBelowMiddle()
                Cell(example, text, fitting, lowered.roundToInt(), IntSize(layout.size.width + sides, height))
            }
        }
    }
}

/** How far the line that the letters stand on is below the middle. */
private fun TextLayoutResult.baseBelowMiddle(): Float = firstBaseline - size.height / 2f

/** The [text] in one line, a little smaller if it has to be, or else in two lines. */
private fun TextMeasurer.fit(text: AnnotatedString, style: TextStyle, width: Int): TextLayoutResult {
    // In em, because a line height in sp does not shrink with the font.
    val lineHeight = (style.lineHeight.value / style.fontSize.value).em
    val largest = style.fontSize.value
    fun at(size: Float, lines: Int) = measure(
        text,
        style.copy(fontSize = size.sp, lineHeight = lineHeight),
        softWrap = lines > 1,
        maxLines = lines,
        constraints = Constraints(maxWidth = width),
    )
    fun sizesFrom(size: Float) = generateSequence(size) { it - SIZE_STEP }.takeWhile { it > SMALLEST_SIZE }
    val smallest = largest * SMALLEST_IN_ONE_LINE
    val inOneLine = sizesFrom(largest).takeWhile { it >= smallest }.map { at(it, 1) }
    val layouts = inOneLine + sizesFrom(smallest).map { at(it, 2) }
    return layouts.firstOrNull { !it.hasVisualOverflow } ?: at(SMALLEST_SIZE, Int.MAX_VALUE)
}

/** The longest beginning of the cells that fits into this [space], in the order of their groups. */
private fun List<Cell>.fittingInto(space: IntSize): List<Cell> = indices.reversed().asSequence()
    .map { last -> take(last + 1).sortedBy { it.example.group } }
    .firstOrNull { it.rowsIn(space.width).sum() <= space.height }
    .orEmpty()

/** The heights of the rows of these cells in this [width], as `FlowRow` fills them. */
private fun List<Cell>.rowsIn(width: Int): List<Int> {
    val heights = mutableListOf<Int>()
    var end = width
    forEach { cell ->
        if (heights.isEmpty() || end + cell.size.width > width) {
            heights += 0
            end = 0
        }
        end += cell.size.width
        heights[heights.lastIndex] = maxOf(heights.last(), cell.size.height)
    }
    return heights
}

@Composable
private fun ExampleChip(cell: Cell, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val click by rememberUpdatedState(onClick)
    val (width, height) = with(LocalDensity.current) { cell.size.width.toDp() to cell.size.height.toDp() }
    Box(
        // A tap between two chips is for the nearer one. Another [onClick] must not end a tap that has begun.
        Modifier.pointerInput(Unit) { detectTapGestures { click() } }.size(width, height),
        Alignment.Center,
    ) {
        // The cell is the touch target, so the chip needs no space of its own around it.
        CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides 0.dp) {
            SuggestionChip(
                onClick,
                label = { Text(cell.text, Modifier.offset { IntOffset(0, cell.lowered) }, style = cell.style) },
                Modifier.testTag(Tags.EXAMPLE).size(width - BetweenChips, height - BetweenRows),
                shape = CircleShape,
                colors = SuggestionChipDefaults.suggestionChipColors(colors.surfaceContainerLow, colors.secondary),
                border = BorderStroke(1.dp, colors.outlineVariant),
                horizontalArrangement = SuggestionChipDefaults.horizontalArrangement(0.dp),
                contentPadding = PaddingValues(horizontal = ChipSide),
            )
        }
    }
}
