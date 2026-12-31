package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp

private val LineHeight = 5.dp
private val MarkDistance = 9.35.dp
private val MarkWidth = 1.6.dp
private val MarkGap = 3.dp
private val ShortMark = 7.dp
private val LongMark = 13.dp
private val GlowHeight = 10.dp

/** Every such mark is a long one. */
private const val LONG_MARKS = 5
private const val MARK_ALPHA = 0.5f
private const val GLOW_ALPHA = 0.25f

/** The line with its marks, and some space below them. */
internal val RulerHeight = LineHeight + MarkGap + LongMark + 3.dp

/** Only the line. */
internal val ThinRulerHeight = 4.dp

/**
 * The amber line that the query stands on, with the marks of a ruler below it if they fit. It reaches the edge of the
 * window behind the system bars and the cutout, at its end only if it [is][isWhole] as wide as the window.
 */
@Composable
internal fun RulerLine(isWhole: Boolean, modifier: Modifier = Modifier) {
    val colors = MaterialTheme.colorScheme
    val insets = WindowInsets.safeDrawing
    val amber = listOf(colors.tertiaryFixed, colors.tertiaryFixedDim)
    val marks = colors.primary.copy(alpha = MARK_ALPHA)
    // Light only shines in the dark.
    val glow = colors.tertiaryFixedDim.copy(alpha = if (colors.surface.luminance() < 0.5f) GLOW_ALPHA else 0f)
    Spacer(
        modifier.drawBehind {
            val isMirrored = layoutDirection == LayoutDirection.Rtl
            val left = insets.getLeft(this, layoutDirection).toFloat()
            val right = insets.getRight(this, layoutDirection).toFloat()
            // Both are measured from the start: in a mirrored layout it is on the right.
            val start = -if (isMirrored) right else left
            val end = size.width + if (isWhole) (if (isMirrored) left else right) else 0f
            scale(if (isMirrored) -1f else 1f, 1f) {
                drawGlow(glow, start, end)
                drawRect(
                    Brush.horizontalGradient(amber, start, end),
                    Offset(start, 0f),
                    Size(end - start, minOf(LineHeight.toPx(), size.height)),
                )
                if (size.height >= (LineHeight + MarkGap + LongMark).toPx()) drawMarks(marks, start, end)
            }
        },
    )
}

private fun DrawScope.drawGlow(color: Color, start: Float, end: Float) {
    if (color.alpha == 0f) return
    val height = GlowHeight.toPx()
    val line = minOf(LineHeight.toPx(), size.height)
    val area = Size(end - start, height)
    drawRect(Brush.verticalGradient(listOf(Color.Transparent, color), -height, 0f), Offset(start, -height), area)
    drawRect(Brush.verticalGradient(listOf(color, Color.Transparent), line, line + height), Offset(start, line), area)
}

private fun DrawScope.drawMarks(color: Color, start: Float, end: Float) {
    val width = MarkWidth.toPx()
    // The round ends are a part of the length.
    val top = (LineHeight + MarkGap).toPx() + width / 2
    var place = start + width / 2
    var index = 0
    while (place < end) {
        val length = (if (index % LONG_MARKS == 0) LongMark else ShortMark).toPx() - width
        drawLine(color, Offset(place, top), Offset(place, top + length), width, StrokeCap.Round)
        place += MarkDistance.toPx()
        index++
    }
}
