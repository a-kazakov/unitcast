package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** How the parts of the screen share the window. It depends on the window only, never on the keyboard. */
internal enum class Arrangement {
    /** One column: the query, then the rest. */
    Stacked,

    /** Low windows, like a phone on its side: the field and the formula at the start, all answers at the end. */
    SideBySide,

    /** Large windows: the query with the main answer at the start, the rest at the end. */
    Wide,
}

internal fun arrangementFor(width: Dp, height: Dp): Arrangement = when {
    height < 480.dp && width >= 480.dp -> Arrangement.SideBySide
    width >= 840.dp -> Arrangement.Wide
    else -> Arrangement.Stacked
}

/** Heights of the parts that are always visible. They never depend on the text, so typing moves nothing. */
internal data class QueryHeights(val field: Dp, val parsed: Dp, val answer: Dp) {
    /** What the query takes: the answer is below the formula, or else [next to it][isAnswerBeside]. */
    fun sum(isAnswerBeside: Boolean): Dp = field + parsed + Gap + if (isAnswerBeside) 0.dp else answer + Gap

    /** The same with one more answer below the main one. */
    fun sumWithRow(row: Dp, isAnswerBeside: Boolean): Dp =
        maxOf(sum(isAnswerBeside), (if (isAnswerBeside) answer else sum(false)) + Gap + row)

    fun scaledTo(height: Dp, isAnswerBeside: Boolean): QueryHeights {
        val gaps = if (isAnswerBeside) Gap else Gap * 2
        val factor = maxOf(0f, (height - gaps) / (sum(isAnswerBeside) - gaps))
        return if (factor >= 1f) this else QueryHeights(field * factor, parsed * factor, answer * factor)
    }
}

/** How the parts share the height: [columns] is what the row of units leaves, if there [is][hasKeys] one. */
internal class Heights(val query: QueryHeights, val columns: Dp, val hasKeys: Boolean)

/** Line heights of the texts, with the font scale of the user. */
internal class LineHeights(
    val field: Dp,
    val parsed: Dp,
    val answer: Dp,
    val smallAnswer: Dp,
    /** One alternative answer. */
    val row: Dp,
    val keys: Dp,
)

/**
 * The most comfortable heights with room for one more answer, or else the smallest ones, which always
 * fit. If the window is too low for the query and the row of units, the query gets all of it.
 */
internal fun heightsFor(lines: LineHeights, height: Dp, isAnswerBeside: Boolean): Heights {
    val levels = listOf(
        QueryHeights(maxOf(56.dp, lines.field + 16.dp), lines.parsed * 2, lines.answer + 20.dp),
        QueryHeights(maxOf(56.dp, lines.field + 16.dp), lines.parsed, lines.answer + 16.dp),
        QueryHeights(maxOf(48.dp, lines.field + 4.dp), lines.parsed, maxOf(48.dp, lines.smallAnswer + 8.dp)),
    )
    val smallest = levels.last()
    // The row has some space around its buttons, so it needs no gap.
    val aboveKeys = height - lines.keys
    val hasKeys = aboveKeys >= smallest.sum(isAnswerBeside) * SMALLEST_SHARE
    val columns = if (hasKeys) aboveKeys else height
    val query = levels.firstOrNull { it.sumWithRow(lines.row, isAnswerBeside) <= columns }
    return Heights(query ?: smallest.scaledTo(columns, isAnswerBeside), columns, hasKeys)
}

/**
 * Places the parts of the screen in the area that the keyboard and the system bars leave free. The [keys] are as wide
 * as this area and have its lower edge for themselves, below all columns. The [examples] get all the space above the
 * keys that the field leaves: they are there only while the other parts are empty.
 *
 * There is one layout for all arrangements on purpose: the field keeps its place in the composition, so it keeps the
 * focus, and with it the keyboard, when the window changes.
 */
@Composable
internal fun ScreenLayout(
    field: @Composable (TextStyle) -> Unit,
    parsed: @Composable () -> Unit,
    answer: @Composable () -> Unit,
    rest: @Composable () -> Unit,
    examples: @Composable () -> Unit,
    keys: @Composable () -> Unit,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val arrangement = arrangementFor(maxWidth, maxHeight)
        val lines = lineHeights(arrangement)
        val policy = remember(arrangement, lines.row, lines.keys) { ScreenMeasurePolicy(arrangement, lines) }
        Layout(
            content = {
                // Exactly six children, in the order that the policy expects.
                BoxWithConstraints(propagateMinConstraints = true) { field(fieldStyle(arrangement).fitting(maxHeight)) }
                Box(propagateMinConstraints = true) { parsed() }
                Box(propagateMinConstraints = true) { answer() }
                Box { rest() }
                Box { examples() }
                // A very low window has room for the query only.
                BoxWithConstraints(propagateMinConstraints = true) { if (maxHeight > 0.dp) keys() }
            },
            // One modifier for the bars, the cutout and the keyboard. It is applied in the layout phase, so the
            // content follows the animation of the keyboard without a delay and without a recomposition.
            modifier = Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing),
            measurePolicy = policy,
        )
    }
}

@Composable
private fun lineHeights(arrangement: Arrangement): LineHeights {
    val type = MaterialTheme.typography
    return with(LocalDensity.current) {
        LineHeights(
            field = fieldStyle(arrangement).lineHeight.toDp(),
            parsed = type.bodyLarge.lineHeight.toDp(),
            answer = type.headlineLarge.lineHeight.toDp(),
            smallAnswer = type.titleLarge.lineHeight.toDp(),
            row = rowHeight(),
            keys = keysHeight(),
        )
    }
}

@Composable
internal fun fieldStyle(arrangement: Arrangement): TextStyle = if (arrangement == Arrangement.SideBySide) {
    MaterialTheme.typography.titleMedium
} else {
    MaterialTheme.typography.titleLarge
}

/** This style, or a smaller one in a window that is so low that a line does not fit into the [height]. */
@Composable
private fun TextStyle.fitting(height: Dp): TextStyle {
    val share = height / with(LocalDensity.current) { lineHeight.toDp() }
    return if (share >= 1f) this else copy(fontSize = fontSize * share, lineHeight = lineHeight * share)
}

/** A full touch target. */
internal val SmallestRow = 48.dp

/** The height of one alternative answer: a full touch target, more with a large font. */
@Composable
internal fun rowHeight(): Dp =
    with(LocalDensity.current) { maxOf(SmallestRow, MaterialTheme.typography.bodyLarge.lineHeight.toDp() + 16.dp) }

/** Texts that shrink to this part of their height can still be read. */
private const val SMALLEST_SHARE = 0.6f

internal val Gap = 4.dp
internal val Margin = 12.dp
internal val WidestColumn = 640.dp

private class ScreenMeasurePolicy(private val arrangement: Arrangement, private val lines: LineHeights) :
    MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val margin = Margin.roundToPx()
        val gap = Gap.roundToPx()
        val width = constraints.maxWidth - 2 * margin
        val height = maxOf(0, constraints.maxHeight - 2 * gap)
        val isStacked = arrangement == Arrangement.Stacked
        val isAnswerBeside = arrangement == Arrangement.SideBySide
        val column = if (isStacked) minOf(width, WidestColumn.roundToPx()) else (width - margin) / 2
        val heights = heightsFor(lines, height.toDp(), isAnswerBeside)
        val keysHeight = if (heights.hasKeys) lines.keys.roundToPx() else 0
        // The columns end here.
        val bottom = gap + height - keysHeight

        fun measure(index: Int, partHeight: Int, partWidth: Int = column) =
            measurables[index].measure(Constraints.fixed(partWidth, maxOf(0, partHeight)))

        // Rounded down, so that together they are never higher than the column.
        val field = measure(FIELD, heights.query.field.toPx().toInt())
        val parsed = measure(PARSED, heights.query.parsed.toPx().toInt())
        val answer = measure(ANSWER, heights.query.answer.toPx().toInt())
        val belowField = gap + field.height + gap
        val answerTop = if (isAnswerBeside) gap else belowField + parsed.height + gap
        val restTop = if (arrangement == Arrangement.Wide) gap else answerTop + answer.height + gap
        val examplesTop = if (isStacked) belowField else gap
        val rest = measure(REST, bottom - restTop)
        val examples = measure(EXAMPLES, bottom - examplesTop)
        val keys = measure(KEYS, keysHeight, constraints.maxWidth)

        return layout(constraints.maxWidth, constraints.maxHeight) {
            val start = if (isStacked) (constraints.maxWidth - column) / 2 else margin
            val end = if (isStacked) start else start + column + margin
            field.placeRelative(start, gap)
            parsed.placeRelative(start, belowField)
            answer.placeRelative(if (isAnswerBeside) end else start, answerTop)
            rest.placeRelative(end, restTop)
            examples.placeRelative(end, examplesTop)
            keys.placeRelative(0, bottom)
        }
    }

    private companion object {
        const val FIELD = 0
        const val PARSED = 1
        const val ANSWER = 2
        const val REST = 3
        const val EXAMPLES = 4
        const val KEYS = 5
    }
}
