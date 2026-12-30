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

    /** Low windows, like a phone on its side: the query at the start, the rest at the end. */
    SideBySide,

    /** Large windows: the history has a column of its own. */
    Wide,
}

internal fun arrangementFor(width: Dp, height: Dp): Arrangement = when {
    height < 480.dp && width >= 480.dp -> Arrangement.SideBySide
    width >= 840.dp -> Arrangement.Wide
    else -> Arrangement.Stacked
}

/** Heights of the parts that are always visible. They never depend on the text, so typing moves nothing. */
internal data class QueryHeights(val field: Dp, val parsed: Dp, val answer: Dp) {
    val sum: Dp = field + parsed + answer + Gap * 2

    fun scaledTo(height: Dp): QueryHeights {
        val factor = (height - Gap * 2) / (sum - Gap * 2)
        return if (factor >= 1f) this else QueryHeights(field * factor, parsed * factor, answer * factor)
    }
}

/** Line heights of the texts, with the font scale of the user. */
internal class LineHeights(val field: Dp, val parsed: Dp, val answer: Dp, val smallAnswer: Dp, val row: Dp)

/** The most comfortable heights that leave [rest] free below them, or else the smallest ones, which always fit. */
internal fun queryHeights(lines: LineHeights, available: Dp, rest: Dp): QueryHeights {
    val levels = listOf(
        QueryHeights(maxOf(56.dp, lines.field + 16.dp), lines.parsed * 2, lines.answer + 20.dp),
        QueryHeights(maxOf(56.dp, lines.field + 16.dp), lines.parsed, lines.answer + 16.dp),
        QueryHeights(maxOf(48.dp, lines.field + 4.dp), lines.parsed, maxOf(48.dp, lines.smallAnswer + 8.dp)),
    )
    return levels.firstOrNull { it.sum + Gap + rest <= available } ?: levels.last().scaledTo(available)
}

/**
 * Places the parts of the screen in the area that the keyboard and the system bars leave free.
 *
 * There is one layout for all arrangements on purpose: the field keeps its place in the composition, so it keeps the
 * focus, and with it the keyboard, when the window changes.
 */
@Composable
internal fun ScreenLayout(
    field: @Composable (Arrangement) -> Unit,
    parsed: @Composable () -> Unit,
    answer: @Composable () -> Unit,
    rest: @Composable (Arrangement) -> Unit,
    modifier: Modifier = Modifier,
    side: @Composable () -> Unit = {},
) {
    BoxWithConstraints(modifier.fillMaxSize()) {
        val arrangement = arrangementFor(maxWidth, maxHeight)
        val lines = lineHeights(arrangement)
        val policy = remember(arrangement, lines.row, lines.field) { ScreenMeasurePolicy(arrangement, lines) }
        Layout(
            content = {
                // Exactly five children, in the order that the policy expects.
                Box(propagateMinConstraints = true) { field(arrangement) }
                Box(propagateMinConstraints = true) { parsed() }
                Box(propagateMinConstraints = true) { answer() }
                Box { rest(arrangement) }
                Box { if (arrangement == Arrangement.Wide) side() }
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
        )
    }
}

@Composable
internal fun fieldStyle(arrangement: Arrangement): TextStyle = if (arrangement == Arrangement.SideBySide) {
    MaterialTheme.typography.titleMedium
} else {
    MaterialTheme.typography.titleLarge
}

/** The height of one alternative answer: a full touch target, more with a large font. */
@Composable
internal fun rowHeight(): Dp =
    with(LocalDensity.current) { maxOf(48.dp, MaterialTheme.typography.bodyLarge.lineHeight.toDp() + 16.dp) }

internal val Gap = 4.dp
private val Margin = 12.dp
private val WidestColumn = 640.dp

private class ScreenMeasurePolicy(private val arrangement: Arrangement, private val lines: LineHeights) :
    MeasurePolicy {
    override fun MeasureScope.measure(measurables: List<Measurable>, constraints: Constraints): MeasureResult {
        val margin = Margin.roundToPx()
        val gap = Gap.roundToPx()
        val width = constraints.maxWidth - 2 * margin
        val height = constraints.maxHeight - 2 * gap
        val isStacked = arrangement == Arrangement.Stacked
        val column = if (isStacked) minOf(width, WidestColumn.roundToPx()) else (width - margin) / 2
        val restNextToQuery = arrangement == Arrangement.SideBySide
        val heights = queryHeights(lines, height.toDp(), if (restNextToQuery) 0.dp else lines.row)

        val query = listOf(heights.field, heights.parsed, heights.answer).mapIndexed { index, part ->
            measurables[index].measure(Constraints.fixed(column, part.roundToPx()))
        }
        val queryHeight = query.sumOf { it.height } + 2 * gap
        val restHeight = if (restNextToQuery) height else maxOf(0, height - queryHeight - gap)
        val rest = measurables[REST].measure(Constraints.fixed(column, restHeight))
        val side = measurables[SIDE].measure(Constraints.fixed(if (isStacked) 0 else column, height))

        return layout(constraints.maxWidth, constraints.maxHeight) {
            val start = if (isStacked) (constraints.maxWidth - column) / 2 else margin
            val end = start + column + margin
            var y = gap
            query.forEach { part ->
                part.placeRelative(start, y)
                y += part.height + gap
            }
            if (restNextToQuery) rest.placeRelative(end, gap) else rest.placeRelative(start, y)
            if (arrangement == Arrangement.Wide) side.placeRelative(end, gap)
        }
    }

    private companion object {
        const val REST = 3
        const val SIDE = 4
    }
}
