package net.akazakov.unitcast.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.ui.theme.inPosterFont
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Answers of an earlier text, which the user cannot copy. */
internal const val STALE_ALPHA = 0.4f

private const val TEXT_SHARE = 0.87f

private val MarkSize = 20.dp

/** Between an answer and what follows it in its row. */
private val MarkGap = 12.dp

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
        shape = MaterialTheme.shapes.small,
    ) {
        BoxWithConstraints(propagateMinConstraints = true) {
            val space = maxHeight
            Row(Modifier.padding(horizontal = SidePadding), spacedBy(MarkGap), Alignment.CenterVertically) {
                val text = AnnotatedString(ShownText(label).text)
                val style = MaterialTheme.typography.displayLargeEmphasized
                    .copy(MaterialTheme.colorScheme.onPrimaryContainer)
                FittingText(text, style, Modifier.weight(1f), maxLines = 2, space = space)
                if (result.oldRatesDate != null) RatesDate(result.oldRatesDate, space)
                CopyMark(copy.isCopied(answer), MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** What the text of an answer leaves of the width of its row. */
internal val RowMargins = SidePadding * 2 + MarkGap + MarkSize

/** Keeps a text of two lines away from the edges of its box: by 4 dp, and by less in a very short window. */
private fun Modifier.clearOfEdges(): Modifier = fillMaxHeight(TEXT_SHARE).wrapContentHeight()

/** Two lines, the second one is the date. If it does not fit into its line, the text shrinks. */
@Composable
private fun RatesDate(date: LocalDate, space: Dp) {
    val text = stringResource(R.string.rates_of, shortDate(date, stringResource(R.string.language)))
    FittingText(
        AnnotatedString(text),
        noteStyle().copy(textAlign = TextAlign.End),
        // Spoken as one phrase, without a pause at the end of the line.
        Modifier.widthIn(max = 72.dp).semantics { contentDescription = text.replace('\n', ' ') },
        maxLines = 2,
        space = space,
    )
}

/** One alternative [answer] as the [line] of a table. */
@Composable
internal fun AnswerRow(
    answer: ShownAnswer,
    line: AnswerLine,
    isStale: Boolean,
    copy: CopyState,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = { copy.copy(answer, answer.text) },
        modifier = modifier
            .testTag(Tags.OPTION)
            .fillMaxWidth()
            .height(rowHeight())
            .alpha(if (isStale) STALE_ALPHA else 1f)
            .copyable(copy.isCopied(answer)),
        enabled = !isStale,
        shape = MaterialTheme.shapes.small,
    ) {
        Row(Modifier.padding(horizontal = SidePadding), spacedBy(MarkGap), Alignment.CenterVertically) {
            FittingText(
                line.text,
                answerStyle(),
                Modifier.weight(1f).clearOfEdges().padding(start = line.start),
                maxLines = 2,
            )
            if (answer.kind == ShownAnswer.Kind.Unix) {
                Text(stringResource(R.string.unix_time).inPosterFont(), style = noteStyle())
            }
            CopyMark(copy.isCopied(answer), MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

/** Something that is not a part of the answer next to it. */
@Composable
private fun noteStyle(): TextStyle =
    MaterialTheme.typography.titleSmall.copy(MaterialTheme.colorScheme.onSurfaceVariant)

/** Day and month in the [language] of the texts: the rates are at most a few days old, and the space is small. */
private fun shortDate(date: LocalDate, language: String): String {
    val locale = formatLocaleOf(language)
    return DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, "MMMd"), locale).format(date)
}

/** A row in a group of [count]. */
internal data class Position(val index: Int, val count: Int)

/** How many whole rows of the height [row] fit into [available]. */
internal fun wholeRows(available: Dp, row: Dp): Int = maxOf(0, (available / row).toInt())

/** Shows that a tap on the answer copies it, or that it has just done so. The answer says the same to TalkBack. */
@Composable
private fun CopyMark(isCopied: Boolean, color: Color) {
    Icon(
        painterResource(if (isCopied) R.drawable.ic_check else R.drawable.ic_copy),
        contentDescription = null,
        Modifier.size(MarkSize),
        tint = color,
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
