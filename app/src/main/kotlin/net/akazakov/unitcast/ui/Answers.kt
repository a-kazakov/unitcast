package net.akazakov.unitcast.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.engine.ShownAnswer
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Answers of an earlier text, which the user cannot copy. */
internal const val STALE_ALPHA = 0.4f

/** The main answer. The text shrinks until all of it is visible. */
@Composable
internal fun MainAnswer(result: Result?, isStale: Boolean, copy: CopyState, modifier: Modifier = Modifier) {
    val answer = result?.answers?.firstOrNull() ?: return
    val text = answer.words()
    Surface(
        onClick = { copy.copy(answer, text) },
        modifier = modifier
            .testTag(Tags.ANSWER)
            .alpha(if (isStale) STALE_ALPHA else 1f)
            .semantics { liveRegion = LiveRegionMode.Polite }
            .copyable(copy.isCopied(answer)),
        enabled = !isStale,
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        Row(Modifier.padding(horizontal = 20.dp), spacedBy(12.dp), Alignment.CenterVertically) {
            val style = MaterialTheme.typography.headlineLargeEmphasized
            FittingText(AnnotatedString(text), style, Modifier.weight(1f), maxLines = 2)
            if (copy.isCopied(answer)) {
                CopiedMark()
            } else if (result.ratesDate != null) {
                FittingText(
                    AnnotatedString(stringResource(R.string.rates_of, shortDate(result.ratesDate))),
                    MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.End),
                    Modifier.widthIn(max = 72.dp),
                    maxLines = 2,
                )
            }
        }
    }
}

/** One alternative answer. */
@Composable
internal fun AnswerRow(
    answer: ShownAnswer,
    position: Position,
    isStale: Boolean,
    copy: CopyState,
    modifier: Modifier = Modifier,
) {
    val text = answer.words()
    Surface(
        onClick = { copy.copy(answer, text) },
        modifier = modifier
            .testTag(Tags.OPTION)
            .fillMaxWidth()
            .height(rowHeight())
            .alpha(if (isStale) STALE_ALPHA else 1f)
            .copyable(copy.isCopied(answer)),
        enabled = !isStale,
        shape = ListItemDefaults.segmentedShapes(position.index, position.count).shape,
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(horizontal = 20.dp), spacedBy(12.dp), Alignment.CenterVertically) {
            val style = MaterialTheme.typography.bodyLarge
            FittingText(AnnotatedString(text), style, Modifier.weight(1f), maxLines = 2)
            if (copy.isCopied(answer)) {
                CopiedMark()
            } else if (answer.kind == ShownAnswer.Kind.Unix) {
                Text(stringResource(R.string.unix_time), style = MaterialTheme.typography.labelMedium)
            }
        }
    }
}

/** Day and month: the rates are at most a few days old, and the space is small. */
private fun shortDate(date: LocalDate): String {
    val locale = Locale.getDefault(Locale.Category.FORMAT)
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale).format(date)
}

/** A row in a group of [count]. */
internal data class Position(val index: Int, val count: Int)

/** How many whole rows of the height [row] fit into [available]. */
internal fun wholeRows(available: Dp, row: Dp): Int =
    maxOf(0, ((available + ListItemDefaults.SegmentedGap) / (row + ListItemDefaults.SegmentedGap)).toInt())

@Composable
private fun CopiedMark() {
    Icon(painterResource(R.drawable.ic_check), contentDescription = null)
}

@Composable
private fun Modifier.copyable(isCopied: Boolean): Modifier {
    val label = stringResource(R.string.copy)
    val copied = stringResource(R.string.copied)
    return semantics {
        onClick(label, null)
        if (isCopied) stateDescription = copied
    }
}
