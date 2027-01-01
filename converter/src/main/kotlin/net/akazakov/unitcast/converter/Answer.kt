package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Scalar
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Notation
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.time.Instant
import java.time.ZonedDateTime

/** One form in which a result can be shown. The numbers are exact; the interface rounds them. */
public sealed interface Answer {
    public class Quantity(
        public val amount: Fraction,
        public val unit: UnitExpression,
        /** An amount that has to be visible, because the user has written it: seconds in `1 h 2 s`. */
        public val step: Fraction? = null,
    ) : Answer

    /**
     * An amount in several units, the largest first, without those whose number is zero. The numbers have no sign and
     * are whole, but the last one may have a fraction. It is rounded here, because that can change the other numbers.
     */
    public class Combined(
        public val isNegative: Boolean,
        public val parts: List<Part>,
        /** The amount without rounding in the smallest of the units, and what the [parts] together are in it. */
        public val whole: Quantity,
        public val sum: Fraction,
    ) : Answer {
        public class Part(public val number: Fraction, public val unit: UnitExpression)
    }

    public class Number(public val value: Fraction) : Answer

    /** A number that is not real, or infinite, with its unit if it has one. */
    public class Unusual(public val value: Scalar, public val unit: UnitExpression?) : Answer

    /** The complex number of this [size] in the direction of an [angle] in [unit]. */
    public class Polar(public val size: Fraction, public val angle: Fraction, public val unit: UnitExpression) : Answer

    public class Percent(public val hundredths: Fraction) : Answer

    public class Digits(public val value: Fraction, public val radix: Int) : Answer

    /** A number that the [notation] has a form for. */
    public class Written(public val value: Fraction, public val notation: Notation) : Answer

    /** What the clocks of a [zone] show. */
    public class LocalTime(
        public val at: ZonedDateTime,
        public val zone: NamedZone,
        /** Whether it is a whole day, without a time. */
        public val isDay: Boolean,
        /** Whether the name of the day in the week belongs to it. */
        public val isNamed: Boolean = false,
    ) : Answer

    /** The time until a moment, or, if it is negative, since then. Zero days are the current day. */
    public class FromNow(public val amount: Fraction, public val unit: UnitExpression) : Answer

    /** Seconds since the Unix epoch. */
    public class Unix(public val seconds: Fraction) : Answer
}

/** What decides about the choice and the order of answers, besides the result itself. */
public class AnswerRequest(
    /** The largest number of answers, at least 1. */
    public val count: Int,
    /** Keys of the units, and of the sets of units, that the user uses, and how much. All of them exist, above zero. */
    public val uses: Map<String, Double>,
    /** The units of the query in its order. */
    public val written: List<UnitExpression>,
    public val now: Instant,
    /** The time zone of the user. */
    public val here: NamedZone,
    /** Keys of the usual units in the country of the user. Each goes before the first unit that measures the same. */
    public val local: Set<String> = emptySet(),
    /** The ids of units whose plain word means another unit to this user, and the ids of those. */
    public val versions: Map<String, String> = emptyMap(),
)
