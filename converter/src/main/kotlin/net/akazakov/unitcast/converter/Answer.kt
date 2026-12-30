package net.akazakov.unitcast.converter

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.time.Instant
import java.time.ZonedDateTime

/** One form in which a result can be shown. The numbers are exact; the interface rounds them. */
public sealed interface Answer {
    public class Quantity(public val amount: Fraction, public val unit: UnitExpression) : Answer

    /** The sum of whole numbers of several units, the largest first; the last number may have a fraction. */
    public class Combined(public val isNegative: Boolean, public val parts: List<Part>) : Answer {
        public class Part(public val number: Fraction, public val unit: CatalogUnit, public val symbol: String)
    }

    public class Number(public val value: Fraction) : Answer

    public class Percent(public val hundredths: Fraction) : Answer

    public class Digits(public val value: Fraction, public val radix: Int) : Answer

    /** What the clocks of a [zone] show. */
    public class LocalTime(
        public val at: ZonedDateTime,
        public val zone: NamedZone,
        /** Whether it is a whole day, without a time. */
        public val isDay: Boolean,
    ) : Answer

    /** The time until a moment, or, if it is negative, since then. */
    public class FromNow(public val amount: Fraction, public val unit: UnitExpression) : Answer

    /** Seconds since the Unix epoch. */
    public class Unix(public val seconds: Fraction) : Answer
}

/** What decides about the choice and the order of answers, besides the result itself. */
public class AnswerRequest(
    /** The largest number of answers, at least 1. */
    public val count: Int,
    /** Keys of the units that the user uses, and how much. All of them exist, and all scores are above zero. */
    public val favourites: Map<String, Double>,
    /** The units of the query in its order. */
    public val written: List<UnitExpression>,
    public val now: Instant,
    /** The time zone of the user. */
    public val here: NamedZone,
)
