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
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.engine.AnswerCopy
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.ui.theme.inPosterFont

/** The texts of the menu begin close to the text of its answer. */
private val MenuStart = 12.dp

/** Five ways of two lines fit between the main answer and the keyboard of a typical phone. */
private val WayPadding = PaddingValues(horizontal = 16.dp, vertical = 5.dp)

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
                onLongClickLabel = stringResource(if (answer.hasCopyWays) R.string.copy_ways else R.string.copy),
                onLongClick = { copy.onLongClick(answer) },
                onClick = { copy.onClick(answer) },
            )
            .semantics { if (copy.isCopied(answer)) stateDescription = copied },
        propagateMinConstraints = true,
    ) {
        content()
        if (copy.isOffered(answer) && !isStale) CopyMenu(copy.ways, copy.menu::dismiss) { copy.copy(answer, it) }
    }
}

/** A screen reader says in words that an [answer] is rounded. */
@Composable
internal fun Modifier.saysRounded(answer: ShownAnswer): Modifier {
    if (answer.roundedAt == null) return this
    val spoken = stringResource(R.string.approximately, answer.label)
    return semantics { contentDescription = spoken }
}

/** The [ways] to copy an answer, each with the text that it copies, or with the beginning of a long number. */
@Composable
private fun CopyMenu(ways: List<AnswerCopy>, onDismiss: () -> Unit, onCopy: (AnswerCopy) -> Unit) {
    OpenMenu(onDismiss, MenuStart) {
        ways.forEachIndexed { index, way ->
            DropdownMenuItem(
                onClick = { onCopy(way) },
                text = {
                    val style = MaterialTheme.typography.titleMedium.directedAs(way.shown)
                    Text(ShownText(way.shown).text.inPosterFont(), style = style)
                },
                shape = MenuDefaults.itemShape(index, ways.size).shape,
                modifier = Modifier.testTag(Tags.COPY),
                supportingText = { Text(way.label()) },
                contentPadding = WayPadding,
            )
        }
    }
}

@Composable
private fun AnswerCopy.label(): String = when (way) {
    AnswerCopy.Way.Number -> stringResource(R.string.copy_number)
    AnswerCopy.Way.Exact -> stringResource(R.string.copy_exact)
    AnswerCopy.Way.WithUnits -> stringResource(R.string.copy_with_units)
    AnswerCopy.Way.WithNames -> stringResource(R.string.copy_with_names)
    AnswerCopy.Way.Formatted -> stringResource(R.string.copy_formatted)
    AnswerCopy.Way.Iso -> stringResource(R.string.copy_iso)
    AnswerCopy.Way.IsoUtc -> stringResource(R.string.copy_iso_utc)
    AnswerCopy.Way.Unix -> stringResource(R.string.unix_time)
    AnswerCopy.Way.Decimals -> stringResource(R.string.copy_decimals)
    AnswerCopy.Way.Precise -> pluralStringResource(R.plurals.copy_digits, digits, digits.toString())
}
