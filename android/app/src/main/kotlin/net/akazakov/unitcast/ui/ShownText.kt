package net.akazakov.unitcast.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import net.akazakov.unitcast.bindings.Span

private const val LEFT_TO_RIGHT = '\u200e'
private const val RIGHT_TO_LEFT = '\u200f'
internal val directionMarks = setOf(LEFT_TO_RIGHT, RIGHT_TO_LEFT)
private const val APPROXIMATELY = '≈'
private const val WORD = """[\p{L}\p{M}]+\.?"""

/** `December 30, 2026`, `30. Dezember 2026`, `30 de diciembre de 2026`, and `2:15:00 pm`. */
private val dates = Regex("""$WORD \d{1,2}, \d{4}|\d{1,2}\.? (?:$WORD ){1,3}\d{4}(?: \p{L}\.)?|:\d\d $WORD""")

/** Numbers whose signs would change places between words that are written from right to left. */
private val signedNumbers = Regex("""[−-][\d.,]+(?:[e^][-−]?\d+)?|[\d.,]+[e^][-−]?\d+""")

/** A sign that belongs before Latin letters, as in `°C`, and would go behind them from right to left. */
private val leadingSigns = Regex("""°(?=\+?[A-Za-z])""")

/**
 * A [line] as the screen shows it, not as it is copied. No line ends in the middle of a date or a time.
 *
 * If the line goes from right to left, so do its words, also those in Latin letters. A name of several such words and
 * a number with signs keep their direction.
 */
internal class ShownText private constructor(
    line: String,
    /** What is not in the line, a sign and invisible marks of the direction, with the places in it. */
    inserted: List<Pair<Int, Char>>,
) {
    /** They are in the order of their places. */
    val marks: List<Pair<Int, Char>> = inserted.sortedBy { it.first }

    /** If the line has a [rounded] number, a sign stands at this place before it. */
    constructor(line: String, rounded: Int? = null) :
        this(line, signAt(rounded) + if (line.isRightToLeft()) marksOf(line) else emptyList())

    val text: String = StringBuilder(dates.replace(line) { it.value.replace(' ', '\u00a0') })
        .apply { marks.asReversed().forEach { (place, mark) -> insert(place, mark) } }
        .toString()

    /** Where the sign of a rounded number is, or `null`. */
    val sign: Span? = text.indexOf(APPROXIMATELY).takeIf { it >= 0 }?.let { Span(it, it + 1) }

    /** Where the text shows the part [span] of the line. */
    fun placeOf(span: Span): Span =
        Span(span.start + marks.count { it.first <= span.start }, span.end + marks.count { it.first < span.end })

    companion object {
        /**
         * The [line] of an amount for a table that goes from right to left, also if it has no words of that direction.
         * Each of its [numbers] keeps its own direction, and so do the words between two of them, as one name. The sign
         * of a [rounded] number goes to its right.
         */
        fun mirrored(line: String, numbers: List<Span>, rounded: Int? = null): ShownText {
            if (line.isRightToLeft()) return ShownText(line, rounded)
            val names = Span(0, line.length).without(numbers).mapNotNull { it.trimmed(line) }
            val marks = (numbers + names).sortedBy { it.start }.flatMap {
                // The second mark from left to right keeps a sign at the end, such as a parenthesis, in its place.
                listOf(
                    it.start to RIGHT_TO_LEFT,
                    it.start to LEFT_TO_RIGHT,
                    it.end to LEFT_TO_RIGHT,
                    it.end to RIGHT_TO_LEFT,
                )
            }
            return ShownText(line, signAt(rounded) + marks)
        }

        /** It goes before the marks of its place. */
        private fun signAt(place: Int?): List<Pair<Int, Char>> = listOfNotNull(place?.to(APPROXIMATELY))

        private fun marksOf(line: String): List<Pair<Int, Char>> {
            val words = line.indices.filter { line[it] == ' ' && !isInsideName(line, it) }
                .map { it + 1 to RIGHT_TO_LEFT }
            val numbers = signedNumbers.findAll(line)
                .flatMap { listOf(it.range.first to LEFT_TO_RIGHT, it.range.last + 1 to RIGHT_TO_LEFT) }
            val signs = leadingSigns.findAll(line).map { it.range.first to LEFT_TO_RIGHT }
            return (words + numbers + signs).sortedBy { it.first }
        }

        /** Whether the [space] is between two words of one name, such as `London, Ontario`, which stay together. */
        private fun isInsideName(line: String, space: Int): Boolean {
            val before = line.substring(0, space).substringAfterLast(' ')
            val after = line.substring(space + 1).substringBefore(' ')
            return before.isForeign() && after.isForeign() && !before.endsWith(')') && !after.startsWith('(')
        }

        /** Whether this is a word whose letters go from left to right. */
        private fun String.isForeign(): Boolean = any { it.isLetter() } && !isRightToLeft() && none { it.isDigit() }
    }
}

/** What the [others], in order, leave of this span. */
private fun Span.without(others: List<Span>): List<Span> = buildList {
    var from = start
    others.filter { it.start < end && it.end > start }.forEach {
        if (it.start > from) add(Span(from, it.start))
        from = it.end
    }
    if (from < end) add(Span(from, end))
}

/** This part of the [line] without the spaces at its ends, or `null` if nothing is left. */
private fun Span.trimmed(line: String): Span? {
    val places = (start..<end).filter { line[it] != ' ' }
    return if (places.isEmpty()) null else Span(places.first(), places.last() + 1)
}

internal fun CharSequence.isRightToLeft(): Boolean = any {
    val direction = Character.getDirectionality(it)
    direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT || direction == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
}

/**
 * The style for a [text] of queries and answers, also for the name of a unit on a button. Its direction is the one of
 * its words and not of the screen: without words it is a formula, which goes from left to right everywhere, and °C
 * begins with its sign. It starts at the edge where the screen starts.
 */
@Composable
internal fun TextStyle.directedAs(text: CharSequence): TextStyle {
    val start = if (LocalLayoutDirection.current == LayoutDirection.Rtl) TextAlign.Right else TextAlign.Left
    return copy(
        textDirection = if (text.isRightToLeft()) TextDirection.Rtl else TextDirection.Ltr,
        textAlign = if (textAlign == TextAlign.Unspecified) start else textAlign,
    )
}
