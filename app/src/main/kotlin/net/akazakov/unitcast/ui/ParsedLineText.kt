package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.print.ParsedLine

/** The query as a formula, or what is wrong with it. */
@Composable
internal fun ParsedLineText(
    result: Result?,
    problem: Problem?,
    onWordClick: (AmbiguousWord) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(modifier.padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
        val style = MaterialTheme.typography.bodyLarge
        if (problem != null) {
            FittingText(
                AnnotatedString(stringResource(problem.kind.message())),
                style.copy(color = MaterialTheme.colorScheme.error),
                Modifier.testTag(Tags.PARSED).semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (result != null) {
            val link = SpanStyle(MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
            FittingText(
                linked(result.parsed, result.words, TextLinkStyles(link), onWordClick),
                style.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                Modifier.testTag(Tags.PARSED),
            )
        }
    }
}

/** The text of [line], where each of the [words] can be tapped. */
internal fun linked(
    line: ParsedLine,
    words: List<AmbiguousWord>,
    styles: TextLinkStyles,
    onWordClick: (AmbiguousWord) -> Unit,
): AnnotatedString = with(AnnotatedString.Builder(line.text)) {
    words.forEach { word ->
        val printed = line.placeOf(word.span) ?: return@forEach
        addLink(LinkAnnotation.Clickable("word", styles) { onWordClick(word) }, printed.start, printed.end)
    }
    toAnnotatedString()
}

/** Where the formula shows the [word] of the query: the smallest segment that comes from it. */
private fun ParsedLine.placeOf(word: Span): Span? = segments
    .filter { it.source.start <= word.start && word.end <= it.source.end && it.printed.start < it.printed.end }
    .minByOrNull { it.source.end - it.source.start }
    ?.printed
