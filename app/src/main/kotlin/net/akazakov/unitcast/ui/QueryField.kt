package net.akazakov.unitcast.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R

@Composable
internal fun QueryField(
    state: TextFieldState,
    problem: Problem?,
    style: TextStyle,
    onDone: () -> Unit,
    onClear: () -> Unit,
    onHistoryClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val label = stringResource(R.string.query)
    val message = problem?.let { stringResource(it.kind.message()) }
    val mark = SpanStyle(colors.error, background = colors.errorContainer, textDecoration = TextDecoration.Underline)
    BasicTextField(
        state = state,
        modifier = modifier
            .testTag(Tags.FIELD)
            .semantics {
                contentDescription = label
                if (message != null) error(message)
            },
        textStyle = style.copy(color = colors.onSurface),
        cursorBrush = SolidColor(colors.primary),
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None,
            autoCorrectEnabled = false,
            keyboardType = KeyboardType.Text,
            imeAction = ImeAction.Done,
        ),
        // Not calling the default action keeps the keyboard open.
        onKeyboardAction = { onDone() },
        lineLimits = TextFieldLineLimits.SingleLine,
        outputTransformation = problem?.let { markOf(it, mark) },
        decorator = { innerField ->
            Surface(shape = MaterialTheme.shapes.extraLarge, color = colors.surfaceContainerHigh) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onHistoryClick) {
                        Icon(painterResource(R.drawable.ic_history), stringResource(R.string.history))
                    }
                    Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (state.text.isEmpty()) {
                            Text(
                                stringResource(R.string.query_hint),
                                color = colors.onSurfaceVariant,
                                overflow = TextOverflow.Ellipsis,
                                maxLines = 1,
                                style = style,
                            )
                        }
                        innerField()
                    }
                    Box(Modifier.size(48.dp)) {
                        if (state.text.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    onClear()
                                    state.clearText()
                                },
                            ) {
                                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.clear))
                            }
                        }
                    }
                }
            }
        },
    )
}

/** Marks the place of the [problem] while the field still has the text that it belongs to. */
private fun markOf(problem: Problem, style: SpanStyle) = OutputTransformation {
    if (originalText.contentEquals(problem.text)) {
        // A problem at the very end of the text has no character of its own: mark the last one.
        val end = problem.span.end.coerceIn(minOf(1, length), length)
        val start = problem.span.start.coerceIn(0, maxOf(end - 1, 0))
        if (start < end) addStyle(style, start, end)
    }
}
