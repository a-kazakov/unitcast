package net.akazakov.unitcast.ui

import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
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
        autoSize = TextAutoSize.StepBased(minFontSize = smallest, maxFontSize = style.fontSize, stepSize = 0.5.sp),
        maxLines = maxLines,
        onTextLayout = onTextLayout,
        // In em, because a line height in sp does not shrink with the font.
        style = style.copy(lineHeight = 1.2.em),
    )
}
