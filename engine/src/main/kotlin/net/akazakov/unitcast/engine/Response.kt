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
        /** One or more answers. The first is the main one, the others say the same thing in other units. */
        public val answers: List<ShownAnswer>,
        /** Whether the exchange rates matter, so the interface should show their date. */
        public val usesRates: Boolean,
        /** Keys of the units in the query as it was understood, the target included, without repetitions. */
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

/** One answer as text. */
public class ShownAnswer(
    public val kind: Kind,
    /** The number with separators of the locale, or the whole text of a date. */
    public val number: String,
    /** The short name of the unit; empty if there is none. */
    public val unit: String = "",
    /** Identifies the unit, even in [Options.favourites]; `null` if there is none. */
    public val key: String? = null,
) {
    /** The whole answer, as a tap copies it. */
    public val text: String = when {
        unit.isEmpty() || unit in attachedUnits -> number + unit
        else -> "$number $unit"
    }

    override fun toString(): String = text

    public enum class Kind {
        Quantity,

        /** One amount in several units, such as `1h30m`. */
        Combined,
        Number,
        Percent,

        /** A number in a base other than ten. */
        Digits,

        /** A date, or a date and a time, with the zone. */
        LocalTime,

        /** The signed time from now to the moment of the query: `+3 h` lies ahead, `−2 days` has passed. */
        FromNow,

        /** Seconds since the Unix epoch. */
        Unix,
    }

    private companion object {
        /** Signs that follow a number without a space, unlike `°C`. */
        val attachedUnits = setOf("%", "°")
    }
}
