package net.akazakov.unitcast.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.BaselineShift
import androidx.compose.ui.unit.em
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.calculation.ExactAnswer
import net.akazakov.unitcast.calculation.ShownAnswer

/** How an amount looks: its units are in the style of its [text], and its numbers stand out from them. */
internal data class AmountStyle(
    val text: TextStyle,
    private val numberWeight: FontWeight?,
    private val numberColor: Color,
    /** For the meaning of a target, which is not a part of the amount. */
    val targetColor: Color,
    private val signColor: Color,
    /** Between the first number and its unit in em, besides the space. */
    val gap: Float = NUMBER_GAP,
) {
    val numbers: SpanStyle get() = SpanStyle(numberColor, fontWeight = numberWeight)
    val firstGap: SpanStyle get() = SpanStyle(letterSpacing = gap.em)

    /**
     * The mark of a rounded number is narrower and paler than its digits, because it is no part of it. Its middle is
     * on the height of theirs.
     */
    val sign: SpanStyle
        get() = SpanStyle(
            signColor,
            fontSize = 0.96.em,
            fontWeight = FontWeight.Normal,
            baselineShift = BaselineShift(0.045f),
            letterSpacing = 0.15.em,
        )
}

/** In the column, all digits have the same width, so that those of the same value are below each other. */
private const val EQUAL_DIGITS = "tnum"

/** Between a number and the name of its unit in em, besides the space. */
internal const val NUMBER_GAP = 0.12f
private val NumberGap = SpanStyle(letterSpacing = NUMBER_GAP.em)

/** Between a unit and the next number of the same amount: clearly wider. */
private val PartGap = SpanStyle(letterSpacing = 0.4.em)

/** Widens the spaces around the numbers of the [answer], but not those around a sign like the one in `5 ft + 9 in`. */
private fun AnnotatedString.Builder.addSpaces(answer: ShownAnswer, shown: ShownText, first: SpanStyle) {
    val label = answer.label
    fun widen(index: Int, style: SpanStyle) {
        if (label.getOrNull(index) != ' ') return
        val space = shown.placeOf(Span(index, index + 1))
        addStyle(style, space.start, space.end)
    }
    answer.numbers.forEachIndexed { index, number -> widen(number.end, if (index == 0) first else NumberGap) }
    answer.numbers.drop(1).filter { label.getOrNull(it.start - 2) !in signs }.forEach { widen(it.start - 1, PartGap) }
}

private val signs = setOf('+', '-', MINUS)
private const val MINUS = '\u2212'

/** A [text] whose first number, or all of it if it is no amount, ends at this [end]. */
internal class AmountText(val text: AnnotatedString, val end: Int)

/**
 * The [answer] in this [style], with a sign before its number if it is rounded. In a table from right to left, an
 * amount [is mirrored][isMirrored], and the sign is on the right of everything else too.
 */
internal fun amountText(answer: ShownAnswer, style: AmountStyle, isMirrored: Boolean = false): AmountText {
    val label = answer.label
    val rounded = answer.roundedAt
    val shown = when {
        isMirrored && answer.numbers.isNotEmpty() -> ShownText.mirrored(label, answer.numbers, rounded)
        isMirrored && rounded != null -> ShownText.mirrored(label, listOf(Span(0, label.length)), rounded)
        else -> ShownText(label, rounded)
    }
    val styled = AnnotatedString.Builder(shown.text)
    fun mark(span: Span, style: SpanStyle) = shown.placeOf(span).let { styled.addStyle(style, it.start, it.end) }

    if (answer.numbers.isEmpty()) {
        mark(Span(0, answer.text.length), style.numbers)
    } else {
        answer.numbers.forEach { mark(it, style.numbers) }
        mark(Span(0, answer.numbers.first().end), SpanStyle(fontFeatureSettings = EQUAL_DIGITS))
        styled.addSpaces(answer, shown, style.firstGap)
    }
    if (label.length > answer.text.length) mark(Span(answer.text.length, label.length), SpanStyle(style.targetColor))
    shown.sign?.let { styled.addStyle(style.sign, it.start, it.end) }
    val first = answer.numbers.firstOrNull()?.takeIf { it.start == 0 } ?: Span(0, answer.text.length)
    return AmountText(styled.toAnnotatedString(), shown.placeOf(first).end)
}

/** The [exact] form of an answer. The answer above it has the unit, so this is only the number. */
internal fun exactText(exact: ExactAnswer, style: AmountStyle): AnnotatedString =
    AnnotatedString(exact.number, style.numbers)
