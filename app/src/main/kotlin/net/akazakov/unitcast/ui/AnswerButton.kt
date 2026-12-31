package net.akazakov.unitcast.ui

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.engine.AnswerCopy
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.ui.theme.inPosterFont

/** The texts of the menu begin close to the text of its answer. */
private val MenuStart = 12.dp

/** Four ways of two lines fit between the main answer and the keyboard of a usual phone. */
private val WayPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)

/** Everything about the [answer] in its place. A tap copies it, and a long press opens a menu with other ways. */
@Composable
internal fun AnswerButton(
    answer: ShownAnswer,
    isStale: Boolean,
    copy: CopyState,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val copied = stringResource(R.string.copied)
    val hasChoice = answer.copies.size > 1
    Box(
        modifier
            .minimumInteractiveComponentSize()
            .alpha(if (isStale) STALE_ALPHA else 1f)
            .clip(MaterialTheme.shapes.small)
            .closes(copy.menu)
            .combinedClickable(
                enabled = !isStale,
                onClickLabel = stringResource(R.string.copy),
                role = Role.Button,
                onLongClickLabel = stringResource(if (hasChoice) R.string.copy_ways else R.string.copy),
                onLongClick = { copy.onLongClick(answer) },
                onClick = { copy.onClick(answer) },
            )
            .semantics { if (copy.isCopied(answer)) stateDescription = copied },
        propagateMinConstraints = true,
    ) {
        content()
        if (copy.isOffered(answer) && !isStale) CopyMenu(answer, copy)
    }
}

/** The ways to copy the [answer], each with the text that it copies. */
@Composable
private fun CopyMenu(answer: ShownAnswer, copy: CopyState) {
    OpenMenu(onDismiss = copy.menu::dismiss, MenuStart) {
        answer.copies.forEachIndexed { index, way ->
            DropdownMenuItem(
                onClick = { copy.copy(answer, way) },
                text = {
                    val style = MaterialTheme.typography.titleMedium.directedAs(way.text)
                    Text(ShownText(way.text).text.inPosterFont(), style = style)
                },
                shape = MenuDefaults.itemShape(index, answer.copies.size).shape,
                modifier = Modifier.testTag(Tags.COPY),
                supportingText = { Text(stringResource(way.way.label())) },
                contentPadding = WayPadding,
            )
        }
    }
}

private fun AnswerCopy.Way.label(): Int = when (this) {
    AnswerCopy.Way.Number -> R.string.copy_number
    AnswerCopy.Way.WithUnits -> R.string.copy_with_units
    AnswerCopy.Way.Formatted -> R.string.copy_formatted
}
