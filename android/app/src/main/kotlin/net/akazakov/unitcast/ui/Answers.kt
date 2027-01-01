package net.akazakov.unitcast.ui

import android.text.format.DateFormat
import androidx.compose.foundation.layout.Arrangement.spacedBy
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import net.akazakov.unitcast.R
import net.akazakov.unitcast.bindings.AnswerKind
import net.akazakov.unitcast.calculation.ShownAnswer
import net.akazakov.unitcast.ui.theme.inPosterFont
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Answers of an earlier text, which the user cannot copy. */
internal const val STALE_ALPHA = 0.4f

private const val TEXT_SHARE = 0.87f

/**
 * The lines of a main answer and of its exact form. Both have empty space where they meet, below the digits and above
 * the signs, so together they are higher than their row.
 */
private const val MAIN_SHARE = 0.74f
private const val EXACT_SHARE = 0.41f

private val MarkSize = 20.dp

/** Between an answer and what follows it in its row. */
private val MarkGap = 12.dp

/** The main [answer] as the first line of the [table]. The text shrinks until all of it is visible. */
@Composable
internal fun MainAnswer(
    answer: ShownAnswer,
    table: AnswerTable,
    oldRatesDate: LocalDate?,
    isStale: Boolean,
    copy: CopyState,
    modifier: Modifier = Modifier,
) {
    AnswerButton(
        answer,
        isStale,
        copy,
        modifier.testTag(Tags.ANSWER).semantics { liveRegion = LiveRegionMode.Polite },
    ) {
        BoxWithConstraints(propagateMinConstraints = true) {
            val space = maxHeight
            Row(Modifier.padding(horizontal = SidePadding), spacedBy(MarkGap), Alignment.CenterVertically) {
                MainText(table, answer, space, Modifier.weight(1f))
                if (oldRatesDate != null) RatesDate(oldRatesDate, space)
                CopyMark(copy.isCopied(answer))
            }
        }
    }
}

/** The main [answer] in a row of this [height], whose texts are at most as wide as [width]. */
internal fun mainRow(answer: ShownAnswer, height: Dp, width: Dp): MainRow =
    MainRow(answer, if (answer.exact == null) height else height * MAIN_SHARE, height * EXACT_SHARE, width)

/** The main [answer] in the height [space], with its exact form below it if it has one, which takes no extra space. */
@Composable
private fun MainText(table: AnswerTable, answer: ShownAnswer, space: Dp, modifier: Modifier = Modifier) {
    val main = table.main ?: return
    val form = table.exact
    val exact = answer.exact
    val start = Modifier.padding(start = main.start).saysRounded(answer)
    if (exact == null || form == null) {
        FittingText(main.text, main.style, modifier.then(start), maxLines = 2, space = space)
        return
    }
    val spoken = stringResource(R.string.exact_value, exact.text)
    Box(modifier.fillMaxHeight()) {
        val part = Modifier.fillMaxHeight(MAIN_SHARE).wrapContentHeight()
        FittingText(main.text, main.style, part.then(start), maxLines = 1, space = space)
        FittingText(
            form.text,
            form.style,
            Modifier.align(Alignment.BottomStart)
                .fillMaxHeight(EXACT_SHARE)
                .wrapContentHeight()
                .padding(start = form.start)
                .semantics { contentDescription = spoken },
            maxLines = 1,
            space = space,
        )
    }
}

/** What the text of an answer leaves of the width of its row. */
internal val RowMargins = SidePadding * 2 + MarkGap + MarkSize

private val RatesWidth = 72.dp

/** What the date of old rates takes of the line of the main answer. */
internal val RatesMargin = RatesWidth + MarkGap

/** Keeps a text of two lines away from the edges of its box: by 4 dp, and by less in a very low window. */
private fun Modifier.clearOfEdges(): Modifier = fillMaxHeight(TEXT_SHARE).wrapContentHeight()

/** Two lines, the second one is the date. If it does not fit into its line, the text shrinks. */
@Composable
private fun RatesDate(date: LocalDate, space: Dp) {
    val text = stringResource(R.string.rates_of, shortDate(date, stringResource(R.string.language)))
    FittingText(
        AnnotatedString(text),
        noteStyle().copy(textAlign = TextAlign.End),
        // Spoken as one phrase, without a pause at the end of the line.
        Modifier.widthIn(max = RatesWidth).semantics { contentDescription = text.replace('\n', ' ') },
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
    AnswerButton(answer, isStale, copy, modifier.testTag(Tags.OPTION).fillMaxWidth().height(rowHeight())) {
        Row(Modifier.padding(horizontal = SidePadding), spacedBy(MarkGap), Alignment.CenterVertically) {
            FittingText(
                line.text,
                line.style,
                Modifier.weight(1f).clearOfEdges().padding(start = line.start).saysRounded(answer),
                maxLines = 2,
            )
            if (answer.kind == AnswerKind.UNIX) {
                Text(stringResource(R.string.unix_time).inPosterFont(), style = noteStyle())
            }
            CopyMark(copy.isCopied(answer))
        }
    }
}

/** Something that is not a part of the answer next to it. */
@Composable
private fun noteStyle(): TextStyle =
    MaterialTheme.typography.titleSmall.copy(MaterialTheme.colorScheme.onSurfaceVariant)

/** Day and month in the [language] of the texts: the rates are at most a few days old, and the place is small. */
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
private fun CopyMark(isCopied: Boolean) {
    Icon(
        painterResource(if (isCopied) R.drawable.ic_check else R.drawable.ic_copy),
        contentDescription = null,
        Modifier.size(MarkSize),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** The locale of dates in the [language] of the texts: the one of the system, if it has this language. */
internal fun formatLocaleOf(language: String): Locale =
    Locale.getDefault(Locale.Category.FORMAT).takeIf { it.language == language } ?: Locale.forLanguageTag(language)
