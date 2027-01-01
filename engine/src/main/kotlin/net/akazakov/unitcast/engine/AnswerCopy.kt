package net.akazakov.unitcast.engine

/** One [way] to copy an answer, and the [text] that it copies. */
public class AnswerCopy(
    public val way: Way,
    public val text: String,
    /** The text for a menu: of a number that nobody reads to the end, only the first digits. */
    public val shown: String = text,
    /** How many digits a [precise number][Way.Precise] has, or 0. */
    public val digits: Int = 0,
) {
    public enum class Way {
        /** Only the number, in a form that spreadsheets and other calculators read. */
        Number,

        /** Only the number without rounding, as a formula. */
        Exact,

        /** Such a number with its unit, or all such numbers of the answer with their units. */
        WithUnits,

        /** The same with the full names of the units, as the parsed line has them. */
        WithNames,

        /** As on the screen. */
        Formatted,

        /** A date, or a moment with the offset of the place in the answer, in the form of ISO 8601. */
        Iso,

        /** The same moment in UTC. */
        IsoUtc,

        /** Seconds since the Unix epoch. */
        Unix,

        /** Only the number, but with ten digits after the point. */
        Decimals,

        /** Only the number, but with as many digits as anybody may need. */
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
    /** All of the answer with the full names of its units, or `null` if it has none. */
    public val named: String? = null,
) {
    internal companion object {
        /** The one [number] of an answer, and its [unit] if there is one, also with the full [name] after a space. */
        fun of(number: String, unit: String = "", name: String? = null): PlainAnswer =
            PlainAnswer(number, amountText(number, unit), name?.let { number + it })
    }
}

/**
 * The [formatted] answer, its [exact] number and the [others] in all ways that differ. A minus looks the same in all of
 * them.
 */
internal fun copiesOf(
    formatted: String,
    plain: PlainAnswer?,
    exact: ExactAnswer?,
    others: List<AnswerCopy>,
): List<AnswerCopy> {
    val usual = listOfNotNull(
        plain?.number?.let { AnswerCopy(AnswerCopy.Way.Number, it) },
        exact?.let { AnswerCopy(AnswerCopy.Way.Exact, it.number.withPlainMinus()) },
        plain?.text?.let { AnswerCopy(AnswerCopy.Way.WithUnits, it) },
        plain?.named?.let { AnswerCopy(AnswerCopy.Way.WithNames, it) },
        AnswerCopy(AnswerCopy.Way.Formatted, formatted),
    )
    return (usual + others).distinctBy { it.text.withPlainMinus() }
}

internal fun String.withPlainMinus(): String = replace(MINUS, '-')
