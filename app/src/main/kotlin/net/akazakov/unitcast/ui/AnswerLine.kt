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
import net.akazakov.unitcast.engine.ExactAnswer
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.ui.theme.inPosterFont

/** An answer in a list: its [text], and how far from the edge it [starts][start]. */
internal class AnswerLine(val text: AnnotatedString, val start: Dp)

/**
 * The [answers] below each other as a table: the first number of each amount ends where the others end, and its unit
 * follows. An answer that is no amount starts at the edge.
 *
 * The column is as wide as the widest number of the table. An amount that does not fit into the line of this [width]
 * with its number in the column is a line of its own, which starts at the edge. So is one whose number takes more than
 * one half of the line, so a very long number changes nothing for the others.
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
        val line = with(density) { (width - 2.dp).toPx() }
        val amounts = answers.mapNotNull { answer ->
            val end = answer.numbers.firstOrNull()?.takeIf { it.start == 0 }?.end ?: return@mapNotNull null
            val text = AmountText(answer, isMirrored = false, digits, target).text
            answer to Widths(widthOf(text.subSequence(0, end)), widthOf(text.subSequence(end, text.length)))
        }.toMap()
        val column = columnOf(amounts.values.filter { it.number <= line / 2 }, line)
        answers.map { answer ->
            val own = amounts[answer]?.takeIf { it.fitsInto(column, line) }?.number
            val text = AmountText(answer, isMirrored && own != null, digits, target).text
            AnswerLine(text, with(density) { (column - (own ?: column)).toDp() })
        }
    }
}

/** The widths of the first [number] of an amount and of the [rest] after it. */
private class Widths(val number: Int, val rest: Int) {
    fun fitsInto(column: Int, line: Float): Boolean = number <= column && column + rest <= line
}

/** The width of the widest number, without the [amounts] that do not fit into the [line] next to such a column. */
private tailrec fun columnOf(amounts: List<Widths>, line: Float): Int {
    val column = amounts.maxOfOrNull { it.number } ?: 0
    val fitting = amounts.filter { it.fitsInto(column, line) }
    return if (fitting.size == amounts.size) column else columnOf(fitting, line)
}

/** The main [answer] with the spaces of an amount. */
internal fun mainText(answer: ShownAnswer): AnnotatedString {
    val shown = ShownText(answer.label)
    return AnnotatedString.Builder(shown.text).apply { addSpaces(answer, shown) }.toAnnotatedString()
}

internal fun exactText(answer: ExactAnswer): AnnotatedString =
    AnnotatedString(ShownText.ofNumber(answer.text, answer.number.length).text)

/** The units of an answer in a list. Its numbers stand out from them. */
@Composable
internal fun answerStyle(): TextStyle = MaterialTheme.typography.headlineSmall.copy(MaterialTheme.colorScheme.primary)

/** In the column, all digits have the same width, so that those of the same value are below each other. */
private const val EQUAL_DIGITS = "tnum"

/** Between a number and the name of its unit, besides the space. */
private val NumberGap = SpanStyle(letterSpacing = 0.12.em)

/** Between a unit and the next number of the same amount: clearly wider. */
private val PartGap = SpanStyle(letterSpacing = 0.4.em)

/** Widens the spaces around the numbers of the [answer], but not those around a sign like the one in `5 ft + 9 in`. */
private fun AnnotatedString.Builder.addSpaces(answer: ShownAnswer, shown: ShownText) {
    val label = answer.label
    fun widen(index: Int, style: SpanStyle) {
        if (label.getOrNull(index) != ' ') return
        val space = shown.placeOf(Span(index, index + 1))
        addStyle(style, space.start, space.end)
    }
    answer.numbers.forEach { widen(it.end, NumberGap) }
    answer.numbers.drop(1).filter { label.getOrNull(it.start - 2) !in signs }.forEach { widen(it.start - 1, PartGap) }
}

private val signs = setOf('+', '-', MINUS)
private const val MINUS = '\u2212'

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
            styled.addSpaces(answer, shown)
        }
        if (label.length > answer.text.length) mark(Span(answer.text.length, label.length), target)
        text = styled.toAnnotatedString()
    }
}
