package net.akazakov.unitcast.engine

/** One [way] to copy an answer, and the [text] that it copies. */
public class AnswerCopy(
    public val way: Way,
    public val text: String,
    /** The text for a menu: of a number that nobody reads to the end, only the first digits. */
    public val shown: String = text,
    /** How many digits a [long number][Way.Precise] has, or 0. */
    public val digits: Int = 0,
) {
    public enum class Way {
        /** Only the number, in a form that spreadsheets and other calculators read. */
        Number,

        /** Such a number with its unit, or all such numbers of the answer with their units. */
        WithUnits,

        /** As on the screen. */
        Formatted,

        /** Only the number, but with a hundred digits, or with all of them if it ends. */
        Precise,
    }
}

/**
 * An answer for other programs: its digits are not in groups, and the minus is the one of the keyboard. The decimal
 * separator is still the one of the locale, as those programs expect it.
 */
public class PlainAnswer(
    /** The number, or `null` if the answer has several. */
    public val number: String?,
    /** All of the answer. */
    public val text: String,
) {
    internal companion object {
        /** The one [number] of an answer, and its [unit] if there is one. */
        fun of(number: String, unit: String = ""): PlainAnswer = PlainAnswer(number, amountText(number, unit))
    }
}

/** The [formatted] answer in all ways that differ. A minus looks the same in all of them. */
internal fun copiesOf(formatted: String, plain: PlainAnswer?): List<AnswerCopy> = listOfNotNull(
    plain?.number?.let { AnswerCopy(AnswerCopy.Way.Number, it) },
    plain?.text?.let { AnswerCopy(AnswerCopy.Way.WithUnits, it) },
    AnswerCopy(AnswerCopy.Way.Formatted, formatted),
).distinctBy { it.text.withPlainMinus() }

internal fun String.withPlainMinus(): String = replace(MINUS, '-')
