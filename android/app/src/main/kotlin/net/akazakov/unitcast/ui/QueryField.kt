package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.insert
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import net.akazakov.unitcast.R
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.ui.theme.SystemWords
import net.akazakov.unitcast.ui.theme.systemWords

/** The query, and at the end of its line the way to clear it, while there is one, and to the other pages. */
@Composable
internal fun QueryField(
    state: TextFieldState,
    problem: Problem?,
    style: TextStyle,
    isCompact: Boolean,
    guard: MenuGuard,
    onDone: () -> Unit,
    onClear: () -> Unit,
    onHistoryClick: () -> Unit,
    onSettingsClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.query)
    val message = problem?.let { stringResource(it.kind.message()) }
    BasicTextField(
        state = state,
        modifier = modifier
            .testTag(Tags.FIELD)
            .semantics {
                contentDescription = label
                if (message != null) error(message)
            },
        textStyle = style.copy(color = colors.onSurface).directedAs(state.text),
        cursorBrush = SolidColor(colors.tertiaryFixedDim),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Done,
        ),
        // Not calling the default action keeps the keyboard open.
        onKeyboardAction = { onDone() },
        lineLimits = TextFieldLineLimits.SingleLine,
        outputTransformation = rememberLook(problem),
        decorator = { innerField ->
            // The query begins where the lines below it do.
            Row(Modifier.padding(start = SidePadding), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.testTag(Tags.QUERY).weight(1f), contentAlignment = Alignment.CenterStart) {
                    if (state.text.isEmpty()) {
                        FittingText(
                            AnnotatedString(stringResource(R.string.query_hint)),
                            style.copy(color = colors.onSurfaceVariant),
                            maxLines = 1,
                        )
                    }
                    innerField()
                }
                if (state.text.isNotEmpty()) {
                    Action(
                        R.drawable.ic_close,
                        R.string.clear,
                        onClick = {
                            onClear()
                            state.clearText()
                        },
                    )
                }
                // They are at the edge in every state, so nothing jumps when a text appears.
                PageButtons(isCompact, guard, onHistoryClick, onSettingsClick)
            }
        },
    )
}

/**
 * Shows the words in the same order as the examples and the parsed line, puts those that the poster font does not have
 * into the font of the system, and marks the place of the [problem] while the field still has the text that it belongs
 * to. It is the same object with and without a problem: another one would connect the keyboard again, and a character
 * typed meanwhile would be lost.
 */
@Composable
private fun rememberLook(problem: Problem?): OutputTransformation {
    val colors = MaterialTheme.colorScheme
    val style by rememberUpdatedState(
        SpanStyle(colors.error, background = colors.errorContainer, textDecoration = TextDecoration.Underline),
    )
    val current by rememberUpdatedState(problem)
    return remember {
        OutputTransformation {
            // The marks change the order of the words on the screen. They are not in the text that the user edits.
            val shown = ShownText(originalText.toString())
            shown.marks.asReversed().forEach { (place, mark) -> insert(place, mark.toString()) }
            fun mark(part: Span, style: SpanStyle) = shown.placeOf(part).let { addStyle(style, it.start, it.end) }

            originalText.systemWords().forEach { mark(Span(it.first, it.last + 1), SystemWords) }
            val span = current?.takeIf { originalText.contentEquals(it.text) }?.span ?: return@OutputTransformation
            // A problem at the very end of the text has no character of its own: mark the last one.
            val length = originalText.length
            val end = span.end.coerceIn(minOf(1, length), length)
            val start = span.start.coerceIn(0, maxOf(end - 1, 0))
            if (start < end) mark(Span(start, end), style)
        }
    }
}
