package net.akazakov.unitcast.ui

import androidx.compose.foundation.text.InlineTextContent
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.ui.theme.inPosterFont

/**
 * Text in a [style] of the poster font that shrinks until all of it is visible in the space that it gets. Colour and
 * alignment are in the style too. The sizes of the [controls] between its characters are in em, so they shrink with it.
 *
 * If the space can change while the text is there, [space] is its height. Without it, a text that has shrunk stays
 * small when only the height grows: Compose sees that it still fits and does not look for a larger size.
 */
@Composable
internal fun FittingText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    controls: Map<String, InlineTextContent> = emptyMap(),
    space: Dp = Dp.Unspecified,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    // The limit is in dp: with a large font scale, sp would stop the text from shrinking far enough.
    // Controls need some space between the lines. Without them, the lines of a shrunk text are close to each other.
    val ownHeight = style.lineHeight.value / style.fontSize.value
    val (smallest, lineHeight) = if (controls.isEmpty()) 6.dp to minOf(ownHeight, 1.2f).em else 5.dp to 1.4.em
    // Another callback makes Compose forget the size that it has found. It does not compare `autoSize`.
    val callback = remember(space, style.fontSize, onTextLayout) {
        { layout: TextLayoutResult -> onTextLayout(layout) }
    }
    val widest = controls.values.maxOfOrNull { it.placeholder.width.value } ?: 0f
    Text(
        text = text.inPosterFont(),
        modifier = modifier,
        autoSize = LargestFit(with(LocalDensity.current) { smallest.toSp() }, style.fontSize, widest),
        maxLines = maxLines,
        inlineContent = controls,
        onTextLayout = callback,
        // In em, because a line height in sp does not shrink with the font.
        style = style.copy(lineHeight = lineHeight).directedAs(text),
    )
}

/**
 * The [largest] size, or else one below it at which the whole text has been seen to fit. `TextAutoSize.StepBased`
 * rounds the size that it has tried, and lines may break differently at the rounded one: then the end was cut off.
 */
private data class LargestFit(
    private val smallest: TextUnit,
    private val largest: TextUnit,
    /** The width of the widest control in em. It cannot be broken, and the text does not notice if it is too wide. */
    private val widest: Float,
) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        fun fits(size: TextUnit) =
            size.toPx() * widest <= constraints.maxWidth && !performLayout(constraints, text, size).hasVisualOverflow
        if (largest <= smallest || fits(largest)) return largest
        var fitting = smallest.value
        var tooLarge = largest.value
        while (tooLarge - fitting > PRECISION) {
            val middle = (fitting + tooLarge) / 2
            if (fits(middle.sp)) fitting = middle else tooLarge = middle
        }
        return fitting.sp
    }

    private companion object {
        /** In sp. */
        const val PRECISION = 0.5f
    }
}
