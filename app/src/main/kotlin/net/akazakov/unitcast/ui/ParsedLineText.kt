package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.SelectableDropdownMenuItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import androidx.navigationevent.NavigationEventInfo
import androidx.navigationevent.compose.NavigationBackHandler
import androidx.navigationevent.compose.rememberNavigationEventState
import net.akazakov.unitcast.R
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.engine.WordChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.print.ParsedLine

/** The query as a formula, or what is wrong with it. */
@Composable
internal fun ParsedLineText(state: ScreenState, onPick: (PickedReading) -> Unit, modifier: Modifier = Modifier) {
    Box(modifier.padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
        if (state.problem != null) {
            FittingText(
                AnnotatedString(stringResource(state.problem.kind.message())),
                MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.error),
                Modifier.testTag(Tags.PARSED).semantics { liveRegion = LiveRegionMode.Polite },
            )
        } else if (state.result != null) {
            Formula(state.result, state.isStale, onPick)
        }
    }
}

/** The formula of a [result]. A tap on an ambiguous word opens a menu of its readings at the word. */
@Composable
private fun Formula(result: Result, isStale: Boolean, onPick: (PickedReading) -> Unit) {
    var tapped by remember(result) { mutableStateOf<WordChoice?>(null) }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    val link = SpanStyle(MaterialTheme.colorScheme.primary, textDecoration = TextDecoration.Underline)
    // Remembered, because links are never equal: a new text would be laid out again, and so on without end.
    val line = remember(result, isStale, link) {
        linked(result.parsed, if (isStale) emptyList() else result.words, TextLinkStyles(link)) { tapped = it }
    }
    Box(Modifier.alpha(if (isStale) STALE_ALPHA else 1f)) {
        FittingText(
            line,
            MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
            Modifier.testTag(Tags.PARSED),
            onTextLayout = { layout = it },
        )
        val word = tapped.takeUnless { isStale }
        val place = word?.let { result.parsed.placeOf(it.span) }
        if (word != null && place != null) {
            Readings(
                word,
                onClick = {
                    tapped = null
                    onPick(it)
                },
                onDismiss = { tapped = null },
                layout?.let { Modifier.over(it, place) } ?: Modifier,
            )
        }
    }
}

/** The meanings that [word] can have in this query, in a menu below the place that [modifier] covers. */
@Composable
private fun Readings(
    word: WordChoice,
    onClick: (PickedReading) -> Unit,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier,
) {
    NavigationBackHandler(rememberNavigationEventState(NavigationEventInfo.None), onBackCompleted = onDismiss)
    Box(modifier) {
        // A menu that takes the focus would close the keyboard. This one is drawn above it and closes on any other tap.
        DropdownMenu(
            expanded = true,
            onDismiss,
            properties = PopupProperties(focusable = false),
            shape = MaterialTheme.shapes.large,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ) {
            word.options.forEachIndexed { index, option ->
                SelectableDropdownMenuItem(
                    selected = option.reading == word.selected,
                    onClick = { onClick(PickedReading.of(word.span, option.reading)) },
                    text = { Text(option.name) },
                    shapes = MenuDefaults.itemShape(index, word.options.size),
                    modifier = Modifier.testTag(Tags.READING),
                    selectedLeadingIcon = { Icon(painterResource(R.drawable.ic_check), contentDescription = null) },
                )
            }
        }
    }
}

/** Takes the place of the characters [range] of a [text] that starts at the same point. */
@Composable
private fun Modifier.over(text: TextLayoutResult, range: Span): Modifier {
    val bounds = remember(text, range) { text.getPathForRange(range.start, range.end).getBounds() }
    val isMirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    val start = if (isMirrored) text.size.width - bounds.right else bounds.left
    return with(LocalDensity.current) {
        offset(start.toDp(), bounds.top.toDp()).size(bounds.width.toDp(), bounds.height.toDp())
    }
}

/** The text of [line], where each of the [words] can be tapped. */
internal fun linked(
    line: ParsedLine,
    words: List<WordChoice>,
    styles: TextLinkStyles,
    onWordClick: (WordChoice) -> Unit,
): AnnotatedString = with(AnnotatedString.Builder(ShownText(line.text).text)) {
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
    ?.let { ShownText(text).placeOf(it.printed) }
