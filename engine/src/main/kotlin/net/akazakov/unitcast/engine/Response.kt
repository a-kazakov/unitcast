package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.EvaluationError
import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.units.dimension

/** What the engine makes of a request. */
public sealed interface Response {
    /** The query has an answer. */
    public class Answered(
        /** The query as a formula. */
        public val parsed: ParsedLine,
        /** Words with other readings. Those of the target are none of them, because each one has its own answer. */
        public val alternatives: List<WordChoice>,
        /**
         * One or more answers. The first is the main one. The others say the same in other units, or, if the target of
         * the query could mean several units or places, they are for the others, however many there are.
         */
        public val answers: List<ShownAnswer>,
        /** Whether the exchange rates matter, so the interface should show their date. */
        public val usesRates: Boolean,
        /**
         * Keys of the units in the query as it was understood, the target included unless it could mean others, of the
         * set of units that it asks for, of the places that the user has picked, and of the words with other meanings
         * in other languages, without repetitions.
         */
        public val units: List<String>,
        /** The codes of the languages in which the query is written, as far as its words leave no doubt. */
        public val languages: Set<String>,
        /**
         * What every ambiguous word means now, including those of the target, whose first meaning has the main answer.
         * With
         * these [Options.readings] the query keeps its meaning.
         */
        public val readings: List<ReadingChoice>,
        /** Whether the target could mean several units or places, so no answer can take the place of another. */
        public val hasManyTargets: Boolean,
        /** The dimension of the units that may follow the query as its target; `null` if there is no place for one. */
        private val open: Dimension?,
    ) : Response {
        /** Whether the query is an amount that is not converted yet, and the unit [key] would be a new one for it. */
        public fun convertsTo(key: String): Boolean =
            open != null && usualKeyOf(key) !in units.map(::usualKeyOf) && unitOf(key)?.dimension() == open
    }

    /** The query has no meaning. */
    public class NotUnderstood(public val error: ParseError) : Response

    /** The query has a meaning, but no value. */
    public class NotComputable(
        public val error: EvaluationError,
        public val parsed: ParsedLine,
        public val alternatives: List<WordChoice>,
    ) : Response
}

internal fun amountText(number: String, unit: String): String =
    if (unit.none { it.isLetterOrDigit() }) number + unit else "$number $unit"

/** One answer as text. */
public class ShownAnswer(
    public val kind: Kind,
    /** The number with separators of the locale, or the whole text of a date. */
    public val number: String,
    /** The short name of the unit; empty if there is none. */
    public val unit: String = "",
    /** Identifies the unit, even in [Options.favourites]; `null` if there is none. */
    public val key: String? = null,
    /** The keys of all units in it, of their set, and of the place if the query has another one first. */
    public val units: List<String> = listOfNotNull(key),
    /**
     * Where the numbers of an amount are in the [text], each of them before its unit. Empty if the answer is not an
     * amount,
     * but a plain number, a formula, a date or a phrase.
     */
    public val numbers: List<Span> = if (unit.isEmpty()) emptyList() else listOf(Span(0, number.length)),
    /** The meaning of the target that the answer is for, if there are others and it does not name this one itself. */
    private val target: String = "",
    /** The same for other programs, or `null` if the answer is not a number and has none before a unit. */
    private val plain: PlainAnswer? = null,
    /** Calculates the number with more digits, or `null` if the answer is not one number. */
    private val long: (() -> List<AnswerCopy>)? = null,
    /**
     * Where the first number of the [text] starts if the answer has more digits than the text shows, and `null` if it
     * shows all of them. An error of the arithmetic is not a digit.
     */
    public val roundedAt: Int? = null,
    /**
     * The number of the main answer without rounding, if it has a short form that says more than the digits. It is one
     * of the [copies], and not a part of the others.
     */
    public val exact: ExactAnswer? = null,
    /** Ways to copy it that no number has. */
    private val others: List<AnswerCopy> = emptyList(),
) {
    /** The answer in a form that can be typed again. A sign follows the number without a space. */
    public val text: String = amountText(number, unit)

    /** The answer as it is shown, with the meaning of the target in parentheses if the [text] does not name it. */
    public val label: String = if (target.isEmpty()) text else "$text ($target)"

    /** All ways to copy the answer whose texts differ, at least one. A tap uses the first. */
    public val copies: List<AnswerCopy> = copiesOf(text, plain, exact, others)

    /** The same answer for a [target], a copy of which is a use of these [units]. */
    internal fun of(target: String, units: List<String>): ShownAnswer =
        ShownAnswer(kind, number, unit, key, units, numbers, target, plain, long, roundedAt, exact, others)

    /** The same answer for a place where only the digits are shown. */
    internal fun withoutExact(): ShownAnswer = if (exact == null) {
        this
    } else {
        ShownAnswer(kind, number, unit, key, units, numbers, target, plain, long, roundedAt)
    }

    /** Whether there can be [preciseCopies]. */
    public val mayBePrecise: Boolean get() = long != null

    /**
     * Whether to expect several ways to copy. Only the [preciseCopies] could tell for sure: in rare cases a number that
     * is not rounded on the screen has more digits too.
     */
    public val hasCopyWays: Boolean get() = copies.size > 1 || (mayBePrecise && roundedAt != null)

    /**
     * More ways to copy the answer: its number with ten digits after the point, and with a hundred digits, or with all
     * of them if it ends. None of them repeats another way or says less than the screen, so there may be one or none.
     * It calculates the query again, so it must not run where it would make the interface wait.
     */
    public fun preciseCopies(): List<AnswerCopy> = long?.invoke().orEmpty()

    override fun toString(): String = label

    public enum class Kind {
        Quantity,

        /** One amount in several units, such as `1h30m` or `5 ft 3 in`. */
        Combined,
        Number,
        Percent,

        /** A number in a base other than ten. */
        Digits,

        /** A date, or a date and a time, with the zone. */
        LocalTime,

        /** The time from now to the moment of the query in words: `in 3 h`, `2 days ago`, `today`. */
        FromNow,

        /** Seconds since the Unix epoch. */
        Unix,
    }
}
