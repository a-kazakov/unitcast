package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imeAnimationSource
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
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
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em

/** How the parts of the screen share the window. It depends on the window only, never on the keyboard. */
internal enum class Arrangement {
    /** One column: the query, then the rest. */
    Stacked,

    /** Short windows, like a phone on its side: the formula at the start, all answers at the end. */
    SideBySide,

    /** Large windows: the formula with the main answer at the start, the rest at the end. */
    Wide,
}

internal fun arrangementFor(width: Dp, height: Dp): Arrangement = when {
    height < 480.dp && width >= 480.dp -> Arrangement.SideBySide
    width >= 840.dp -> Arrangement.Wide
    else -> Arrangement.Stacked
}

/** Heights of the parts that are always visible. They never depend on the text, so typing moves nothing. */
internal data class QueryHeights(val field: Dp, val ruler: Dp, val parsed: Dp, val answer: Dp) {
    /** What the query takes: the answer is below the formula, or else [next to it][isAnswerBeside]. */
    fun sum(isAnswerBeside: Boolean): Dp =
        field + ruler + Gap + if (isAnswerBeside) maxOf(parsed, answer) else parsed + answer + Gap

    /** The same with more answers in their place, which need the height [rows]. */
    fun sumWithRows(rows: Dp, arrangement: Arrangement): Dp = when (arrangement) {
        Arrangement.Stacked -> sum(isAnswerBeside = false) + rows
        Arrangement.SideBySide -> maxOf(sum(isAnswerBeside = true), field + ruler + answer + Gap + rows)
        Arrangement.Wide -> maxOf(sum(isAnswerBeside = false), field + ruler + rows)
    }

    fun scaledTo(height: Dp, isAnswerBeside: Boolean): QueryHeights {
        val gaps = if (isAnswerBeside) Gap else Gap * 2
        val factor = maxOf(0f, (height - gaps) / (sum(isAnswerBeside) - gaps))
        return if (factor >= 1f) {
            this
        } else {
            QueryHeights(field * factor, ruler * factor, parsed * factor, answer * factor)
        }
    }
}

/** How the parts share the height: [columns] is what the row of units leaves, if there [is][hasKeys] one. */
internal class Heights(val query: QueryHeights, val columns: Dp, val hasKeys: Boolean)

/** Line heights of the texts, with the user's font scale. */
internal class LineHeights(
    val field: Dp,
    val parsed: Dp,
    val answer: Dp,
    /** One alternative answer. */
    val row: Dp,
    val keys: Dp,
)

/**
 * The comfortable heights if they leave room for another answer, or else the smallest ones, which always fit. If the
 * window is too short for the query and the row of units, the query gets all of it.
 */
internal fun heightsFor(lines: LineHeights, height: Dp, arrangement: Arrangement): Heights {
    val isAnswerBeside = arrangement == Arrangement.SideBySide
    val field = maxOf(56.dp, lines.field + 16.dp)
    val comfortable = QueryHeights(field, RulerHeight, lines.parsed * PARSED_LINES, lines.answer * ANSWER_LINES)
    val smallest =
        QueryHeights(maxOf(48.dp, lines.field + 4.dp), ThinRulerHeight, lines.parsed, maxOf(48.dp, lines.row))
    // The row has some space around its buttons, so it needs no gap.
    val aboveKeys = height - lines.keys
    val hasKeys = aboveKeys >= smallest.sum(isAnswerBeside) * SMALLEST_SHARE
    val columns = if (hasKeys) aboveKeys else height
    val hasRoom = comfortable.sumWithRows(lines.row, arrangement) <= columns
    return Heights(if (hasRoom) comfortable else smallest.scaledTo(columns, isAnswerBeside), columns, hasKeys)
}

/**
 * Places the parts of the screen in the area that the keyboard and the system bars leave free. The [field] is above all
 * columns, and it is on the ruler, which is as wide as the window. It learns whether the window is compact.
 * The [keys] are as wide as this area and have its lower edge to themselves, below all columns. The [examples] get all
 * the space above the keys that the field leaves, even next to the columns: they are there only while the other parts
 * are empty.
 *
 * While the keyboard opens or closes, the heights are those for the higher one of its two states. So they change once,
 * and nothing but the keys moves.
 *
 * The [answers] are at least as high as the main answer and get all the space below it. Only in a wide window, the main
 * answer is alone there, and the [rest] is next to it. If all of them are a list that scrolls, it [covers][coversKeys]
 * the place of the keys too.
 *
 * There is one layout for all arrangements on purpose: the field keeps its place in the composition, so it keeps the
 * focus, and with it the keyboard, when the window changes.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ScreenLayout(
    field: @Composable (style: TextStyle, isCompact: Boolean) -> Unit,
    parsed: @Composable () -> Unit,
    answers: @Composable (isAlone: Boolean) -> Unit,
    rest: @Composable () -> Unit,
    examples: @Composable () -> Unit,
    keys: @Composable () -> Unit,
    coversKeys: Boolean,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val arrangement = arrangementFor(maxWidth, maxHeight)
        val isCompact = maxWidth < CompactWidth
        val lines = lineHeights(arrangement)
        val free = WindowInsets.safeDrawing
        val keyboard = WindowInsets.imeAnimationSource.union(WindowInsets.imeAnimationTarget)
        // Without the place of the keyboard at this moment. Before Android 11, it can still be moving after the end of
        // its animation, if its height has changed twice.
        val covered = WindowInsets.systemBars.union(WindowInsets.displayCutout).union(keyboard)
        val policy = remember(arrangement, lines.row, lines.keys, coversKeys, free, covered) {
            ScreenMeasurePolicy(arrangement, lines, coversKeys) { covered.getBottom(this) - free.getBottom(this) }
        }
        Layout(
            content = {
                // Exactly seven children, in the order that the policy expects.
                BoxWithConstraints(propagateMinConstraints = true) {
                    field(fieldStyle(arrangement).fitting(maxHeight), isCompact)
                }
                RulerLine()
                Box(propagateMinConstraints = true) { parsed() }
                Box(propagateMinConstraints = true) { answers(arrangement == Arrangement.Wide) }
                Box { if (arrangement == Arrangement.Wide) rest() }
                Box { examples() }
                // A very short window has room for the query only.
                BoxWithConstraints(propagateMinConstraints = true) { if (maxHeight > 0.dp) keys() }
            },
            // One modifier for the bars, the cutout and the keyboard. It is applied in the layout phase, so the
            // content follows the animation of the keyboard without a delay and without a recomposition.
            modifier = Modifier.fillMaxSize().windowInsetsPadding(free),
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
            parsed = type.titleMedium.lineHeight.toDp(),
            answer = type.displaySmallEmphasized.lineHeight.toDp(),
            row = rowHeight(),
            keys = keysHeight(),
        )
    }
}

@Composable
internal fun fieldStyle(arrangement: Arrangement): TextStyle = if (arrangement == Arrangement.SideBySide) {
    MaterialTheme.typography.titleLarge
} else {
    MaterialTheme.typography.headlineLarge
}

/** This style, or a smaller one in a window so short that a line does not fit into the [height]. */
@Composable
private fun TextStyle.fitting(height: Dp): TextStyle {
    // Android scales small texts more than large ones, so the height of a line depends on the scaled size of its font.
    val linesPerSize = lineHeight.value / fontSize.value
    return with(LocalDensity.current) {
        val largest = height / linesPerSize
        if (fontSize.toDp() <= largest) this@fitting else copy(fontSize = largest.toSp(), lineHeight = linesPerSize.em)
    }
}

/** A full touch target. */
internal val SmallestRow = 48.dp

/** The height of one alternative answer. */
@Composable
internal fun rowHeight(): Dp = rowHeight(MaterialTheme.typography.headlineSmall)

/** The height of a row with a line in this [style]: a full touch target, more with a large font. */
@Composable
internal fun rowHeight(style: TextStyle): Dp =
    with(LocalDensity.current) { maxOf(SmallestRow, style.lineHeight.toDp() + 16.dp) }

/** A short formula has some space around it. A long one takes two lines and shrinks a little. */
private const val PARSED_LINES = 1.5f

/** The same for the main answer: in two lines, it is about as large as the other answers. */
private const val ANSWER_LINES = 1.4f

/** Texts that shrink to this fraction of their height can still be read. */
private const val SMALLEST_SHARE = 0.6f

internal val Gap = 4.dp
internal val Margin = 12.dp

/** Between the edge of a part and its text, which is at the same distance from the window as the icons. */
internal val SidePadding = 12.dp
internal val WidestColumn = 640.dp

/** Longer rows of short texts are hard to look through. */
private val WidestExamples = 840.dp

/** Windows below this width are of the compact class of Material 3. */
private val CompactWidth = 600.dp

private class ScreenMeasurePolicy(
    private val arrangement: Arrangement,
    private val lines: LineHeights,
    private val coversKeys: Boolean,
    /** What a moving keyboard will still take of the height, or has only just left. Negative if it covers more. */
    private val moving: Density.() -> Int,
) : MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val margin = Margin.roundToPx()
        val gap = Gap.roundToPx()
        // During a rotation the window can briefly have no size.
        val width = maxOf(0, constraints.maxWidth - 2 * margin)
        val height = maxOf(0, constraints.maxHeight - 2 * gap)
        val isStacked = arrangement == Arrangement.Stacked
        val isAnswerBeside = arrangement == Arrangement.SideBySide
        val column = if (isStacked) width else maxOf(0, width - margin) / 2
        val restHeight = maxOf(0, height - moving())
        val heights = heightsFor(lines, restHeight.toDp(), arrangement)
        val keysHeight = if (heights.hasKeys) lines.keys.roundToPx() else 0
        // The columns end here.
        val bottom = gap + height - keysHeight
        val listBottom = if (coversKeys) gap + height else bottom

        fun measure(index: Int, partHeight: Int, partWidth: Int = column) =
            measurables[index].measure(Constraints.fixed(partWidth, maxOf(0, partHeight)))

        // Rounded down, so together they are never higher than the column.
        val field = measure(FIELD, heights.query.field.toPx().toInt(), width)
        // Next to the answer, the formula is as tall as it, so a long one stays large.
        val parsedHeight = with(heights.query) { if (isAnswerBeside) maxOf(parsed, answer) else parsed }
        val parsed = measure(PARSED, parsedHeight.toPx().toInt())
        val rulerTop = gap + field.height
        val ruler = measure(RULER, heights.query.ruler.toPx().toInt(), constraints.maxWidth)
        val belowRuler = rulerTop + ruler.height
        val answerTop = if (isAnswerBeside) belowRuler else belowRuler + parsed.height + gap
        // The main answer and those below it are one part, because they are one table.
        val lowest = maxOf(0, heights.query.answer.toPx().toInt())
        val highest = if (arrangement == Arrangement.Wide) lowest else maxOf(lowest, listBottom - answerTop)
        val answers = measurables[ANSWERS].measure(Constraints(column, column, lowest, highest))
        val rest = measure(REST, listBottom - belowRuler)
        val examplesWidth = minOf(width, WidestExamples.roundToPx())
        val examples = measure(EXAMPLES, gap + restHeight - keysHeight - belowRuler, examplesWidth)
        val keys = measure(KEYS, if (coversKeys) 0 else keysHeight, constraints.maxWidth)

        return layout(constraints.maxWidth, constraints.maxHeight) {
            // The last column ends with the field, even if the width is odd.
            val end = constraints.maxWidth - margin - column
            field.placeRelative(margin, gap)
            ruler.placeRelative(0, rulerTop)
            parsed.placeRelative(margin, belowRuler)
            answers.placeRelative(if (isAnswerBeside) end else margin, answerTop)
            rest.placeRelative(end, belowRuler)
            examples.placeRelative(margin, belowRuler)
            keys.placeRelative(0, bottom)
        }
    }

    private companion object {
        const val FIELD = 0
        const val RULER = 1
        const val PARSED = 2
        const val ANSWERS = 3
        const val REST = 4
        const val EXAMPLES = 5
        const val KEYS = 6
    }
}
