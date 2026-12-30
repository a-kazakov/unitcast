package net.akazakov.unitcast.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.text.modifiers.TextAutoSizeLayoutScope
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp

/** Text that shrinks until all of it is visible in the space that it gets. Colour and alignment are in [style]. */
@Composable
internal fun FittingText(
    text: AnnotatedString,
    style: TextStyle,
    modifier: Modifier = Modifier,
    maxLines: Int = Int.MAX_VALUE,
    onTextLayout: (TextLayoutResult) -> Unit = {},
) {
    // The limit is in dp: with a large font scale, sp would stop the text from shrinking far enough.
    val smallest = with(LocalDensity.current) { 6.dp.toSp() }
    Text(
        text = text,
        modifier = modifier,
        autoSize = LargestFit(smallest, style.fontSize),
        maxLines = maxLines,
        onTextLayout = onTextLayout,
        // In em, because a line height in sp does not shrink with the font.
        style = style.copy(lineHeight = 1.2.em).directedAs(text),
    )
}

/**
 * The [largest] size, or else one below it at which the whole text has been seen to fit. `TextAutoSize.StepBased`
 * rounds the size that it has tried, and lines may break differently at the rounded one: then the end was cut off.
 */
private data class LargestFit(private val smallest: TextUnit, private val largest: TextUnit) : TextAutoSize {
    override fun TextAutoSizeLayoutScope.getFontSize(constraints: Constraints, text: AnnotatedString): TextUnit {
        fun fits(size: TextUnit) = !performLayout(constraints, text, size).hasVisualOverflow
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
