package net.akazakov.unitcast.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.ui.theme.inPosterFont

/** An answer in a list: its [text], and how far from the edge it [starts][start]. */
internal class AnswerLine(val text: AnnotatedString, val start: Dp)

/**
 * The [answers] below each other as a table: the first number of each amount ends where the others end, and its unit
 * follows. An answer that is no amount starts at the edge.
 *
 * An amount belongs to the table if its number fits into one half of the line of this [width] and the rest into the
 * other half. The column is as wide as the widest number of the table. Any other amount is a line of its own, which
 * starts at the edge, so a very long number changes nothing for the others.
 */
@Composable
internal fun answerTable(answers: List<ShownAnswer>, width: Dp): List<AnswerLine> {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = answerStyle()
    val number = MaterialTheme.typography.headlineSmallEmphasized
    val digits = SpanStyle(MaterialTheme.colorScheme.onSurface, fontWeight = number.fontWeight)
    val target = SpanStyle(MaterialTheme.colorScheme.onSurfaceVariant)
    val isMirrored = LocalLayoutDirection.current == LayoutDirection.Rtl
    return remember(measurer, density, style, digits, target, isMirrored, answers, width) {
        fun widthOf(text: AnnotatedString) = measurer.measure(text.inPosterFont(), style, softWrap = false).size.width

        // The width of a whole line may differ from that of its parts by the rounding.
        val half = with(density) { (width / 2 - 1.dp).toPx() }
        val inTable = answers.mapNotNull { answer ->
            val end = answer.numbers.firstOrNull()?.takeIf { it.start == 0 }?.end ?: return@mapNotNull null
            val text = AmountText(answer, isMirrored = false, digits, target).text
            val numberWidth = widthOf(text.subSequence(0, end))
            val fits = numberWidth <= half && widthOf(text.subSequence(end, text.length)) <= half
            if (fits) answer to numberWidth else null
        }.toMap()
        val column = inTable.values.maxOrNull() ?: 0
        answers.map { answer ->
            val own = inTable[answer]
            val text = AmountText(answer, isMirrored && own != null, digits, target).text
            AnswerLine(text, with(density) { (column - (own ?: column)).toDp() })
        }
    }
}

/** The units of an answer in a list. Its numbers stand out from them. */
@Composable
internal fun answerStyle(): TextStyle = MaterialTheme.typography.headlineSmall.copy(MaterialTheme.colorScheme.primary)

/** In the column, all digits have the same width, so that those of the same value are below each other. */
private const val EQUAL_DIGITS = "tnum"

/** Between a number and the name of its unit, besides the space. */
private val NumberGap = 0.12.em

/** The [answer] with its numbers in the style of [digits] and the meaning of its target in the style of [target]. */
private class AmountText(answer: ShownAnswer, isMirrored: Boolean, digits: SpanStyle, target: SpanStyle) {
    val text: AnnotatedString

    init {
        val label = answer.label
        val shown = if (isMirrored) ShownText.mirrored(label, answer.numbers) else ShownText(label)
        val styled = AnnotatedString.Builder(shown.text)
        fun mark(span: Span, style: SpanStyle) = shown.placeOf(span).let { styled.addStyle(style, it.start, it.end) }

        if (answer.numbers.isEmpty()) {
            mark(Span(0, answer.text.length), digits)
        } else {
            answer.numbers.forEach { mark(it, digits) }
            val end = answer.numbers.first().end
            mark(Span(0, end), SpanStyle(fontFeatureSettings = EQUAL_DIGITS))
            if (label.getOrNull(end) == ' ') mark(Span(end, end + 1), SpanStyle(letterSpacing = NumberGap))
        }
        if (label.length > answer.text.length) mark(Span(answer.text.length, label.length), target)
        text = styled.toAnnotatedString()
    }
}
