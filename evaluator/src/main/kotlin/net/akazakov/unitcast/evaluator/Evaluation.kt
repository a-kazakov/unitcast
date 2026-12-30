package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.Target
import java.time.ZonedDateTime

/** What a tree is worth, or why it is worth nothing. */
public sealed interface Evaluation {
    public class Success(public val result: Result) : Evaluation

    public class Failure(public val error: EvaluationError) : Evaluation
}

/** Why a well-formed query has no value, and the part of its text that is to blame. */
public data class EvaluationError(val reason: Reason, val span: Span) {
    public enum class Reason {
        /** The limit can be anything: 0/0, or infinity minus infinity. */
        Undefined,

        /** The operation has no result for this value: the arcsine of 2, 0^0, a day in the year 10000. */
        OutOfDomain,

        /** The number has more digits than anybody would read. */
        TooLarge,

        /** The exchange rates do not have a currency of the query. */
        MissingRate,
    }
}

/** How much a query is. */
public sealed interface Result {
    /** The form that the query asks for, or `null`. */
    public val target: Target?
}

/** A number, or a quantity of anything but time on a calendar. */
public class Amount(
    /** In base units: SI, bits, US dollars, kelvins above absolute zero. */
    public val value: Scalar,
    public val dimension: Dimension,
    /** The form that the operands suggest; `null` for a plain number, or if they suggest none. */
    public val source: Target?,
    override val target: Target?,
    /** Whether the query only names an amount, like `5 ft 3 in`, and does not calculate one. */
    public val isWritten: Boolean,
    /** What the query adds up, if it names the amount in several units. The number in one of them is then new. */
    public val parts: List<AmountPart> = emptyList(),
) : Result

/** A [number] of a [unit] in an amount such as `5 ft 3 in`. */
public data class AmountPart(val number: Fraction, val unit: CatalogUnit)

/** A moment without a fraction of its second, together with the zone whose clock shows it. */
public class PointInTime(
    public val at: ZonedDateTime,
    public val zone: NamedZone,
    /** Whether it stands for a whole day, so that its time of day says nothing. */
    public val isDay: Boolean,
    override val target: Target?,
    /** The form in which the query names exactly this moment, or `null` if it calculates it. */
    public val writtenAs: Target? = null,
) : Result
