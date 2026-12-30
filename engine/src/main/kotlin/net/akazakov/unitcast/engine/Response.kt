package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.EvaluationError
import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.ParseError
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.print.ParsedLine
import net.akazakov.unitcast.units.dimension

/** What the engine makes of a request. */
public sealed interface Response {
    /** The query has an answer. */
    public class Answered(
        /** The query as a formula. */
        public val parsed: ParsedLine,
        /** Words of the query with other readings. Send one back as a choice in [Options] to switch to it. */
        public val alternatives: List<AmbiguousWord>,
        /**
         * One or more answers. The first is the main one. If the query has the name of several places, the next ones
         * are for the other places. The rest say the same as the main one in other units.
         */
        public val answers: List<ShownAnswer>,
        /** Whether the exchange rates matter, so that the interface should show their date. */
        public val usesRates: Boolean,
        /**
         * Keys of the units in the query as it was understood, the target included, of the set of units that it asks
         * for, and of the places that the user has picked, without repetitions.
         */
        public val units: List<String>,
        /** The dimension of the units that may follow the query as its target; `null` if there is no place for one. */
        private val open: Dimension?,
    ) : Response {
        /** Whether the query is an amount that is not converted yet, and the unit [key] would be a new one for it. */
        public fun convertsTo(key: String): Boolean = open != null && key !in units && unitOf(key)?.dimension() == open
    }

    /** The query has no meaning. */
    public class NotUnderstood(public val error: ParseError) : Response

    /** The query has a meaning, but no value. */
    public class NotComputable(
        public val error: EvaluationError,
        public val parsed: ParsedLine,
        public val alternatives: List<AmbiguousWord>,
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
    /** Identifies the unit, also in [Options.favourites]; `null` if there is none. */
    public val key: String? = null,
    /** The keys of all units in it, of their set, and of the place if the query has another one first. */
    public val units: List<String> = listOfNotNull(key),
    /** The places that the answer is for, if the query leaves this open and the answer does not name them itself. */
    private val place: String = "",
) {
    /** The whole answer, as a tap copies it. A sign follows the number without a space, unlike `°C`. */
    public val text: String = amountText(number, unit) + if (place.isEmpty()) "" else " ($place)"

    /** The same answer for a [place], which it does not name itself. */
    internal fun at(place: String): ShownAnswer = ShownAnswer(kind, number, unit, key, units, place)

    /** The same answer, a copy of which is a use of these [units]. */
    internal fun usedAs(units: List<String>): ShownAnswer = ShownAnswer(kind, number, unit, key, units, place)

    override fun toString(): String = text

    public enum class Kind {
        Quantity,

        /** One amount in several units, such as `1h30m` or `5 ft 3 in`. */
        Combined,
        Number,
        Percent,

        /** A number in another base than ten. */
        Digits,

        /** A date, or a date and a time, with the zone. */
        LocalTime,

        /** The time from now to the moment of the query in words: `in 3 h`, `2 days ago`, `today`. */
        FromNow,

        /** Seconds since the Unix epoch. */
        Unix,
    }
}
