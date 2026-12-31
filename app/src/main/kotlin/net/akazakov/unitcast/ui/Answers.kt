package net.akazakov.unitcast.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LocalContentColor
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
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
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

private const val TEXT_SHARE = 0.87f

/** The main answer. The text shrinks until all of it is visible. */
@Composable
internal fun MainAnswer(result: Result?, isStale: Boolean, copy: CopyState, modifier: Modifier = Modifier) {
    val answer = result?.answers?.firstOrNull() ?: return
    val label = answer.label
    Surface(
        onClick = { copy.copy(answer, answer.text) },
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
            FittingText(AnnotatedString(ShownText(label).text), style, Modifier.weight(1f).clearOfEdges(), maxLines = 2)
            if (result.oldRatesDate != null) RatesDate(result.oldRatesDate)
            CopyMark(copy.isCopied(answer))
        }
    }
}

/** Keeps a text of two lines away from the edges of its box: by 4 dp, and by less in a very short window. */
private fun Modifier.clearOfEdges(): Modifier = fillMaxHeight(TEXT_SHARE).wrapContentHeight()

/** Two lines, the second one is the date. If it does not fit into its line, the text shrinks. */
@Composable
private fun RatesDate(date: LocalDate) {
    val text = stringResource(R.string.rates_of, shortDate(date, stringResource(R.string.language)))
    FittingText(
        AnnotatedString(text),
        MaterialTheme.typography.labelSmall.copy(textAlign = TextAlign.End),
        // Spoken as one phrase, without a pause at the end of the line.
        Modifier.widthIn(max = 72.dp).semantics { contentDescription = text.replace('\n', ' ') },
        maxLines = 2,
    )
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
    val label = answer.label
    Surface(
        onClick = { copy.copy(answer, answer.text) },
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
            FittingText(AnnotatedString(ShownText(label).text), style, Modifier.weight(1f).clearOfEdges(), maxLines = 2)
            if (answer.kind == ShownAnswer.Kind.Unix) {
                Text(stringResource(R.string.unix_time), style = MaterialTheme.typography.labelMedium)
            }
            CopyMark(copy.isCopied(answer))
        }
    }
}

/** Day and month in the [language] of the texts: the rates are at most a few days old, and the space is small. */
private fun shortDate(date: LocalDate, language: String): String {
    val locale = formatLocaleOf(language)
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale).format(date)
}

/** A row in a group of [count]. */
internal data class Position(val index: Int, val count: Int)

/** How many whole rows of the height [row] fit into [available]. */
internal fun wholeRows(available: Dp, row: Dp): Int =
    maxOf(0, ((available + ListItemDefaults.SegmentedGap) / (row + ListItemDefaults.SegmentedGap)).toInt())

/** Shows that a tap on the answer copies it, or that it has just done so. The answer says the same to TalkBack. */
@Composable
private fun CopyMark(isCopied: Boolean) {
    val color = LocalContentColor.current
    Icon(
        painterResource(if (isCopied) R.drawable.ic_check else R.drawable.ic_copy),
        contentDescription = null,
        Modifier.size(20.dp),
        tint = if (isCopied) color else color.copy(alpha = 0.6f),
    )
}

@Composable
private fun Modifier.copyable(isCopied: Boolean): Modifier {
    val label = stringResource(R.string.copy)
    val copied = stringResource(R.string.copied)
    return semantics {
        role = Role.Button
        onClick(label, null)
        if (isCopied) stateDescription = copied
    }
}

/** The locale of dates in the [language] of the texts: the one of the system, if it has this language. */
internal fun formatLocaleOf(language: String): Locale =
    Locale.getDefault(Locale.Category.FORMAT).takeIf { it.language == language } ?: Locale.forLanguageTag(language)
