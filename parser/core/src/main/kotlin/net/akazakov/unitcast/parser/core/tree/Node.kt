package net.akazakov.unitcast.parser.core.tree

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import java.math.BigDecimal
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * What a query says, without ambiguity. Nothing is evaluated: a division by zero is still a tree.
 *
 * A value that the query mentions once and uses twice, like the base of a percent change, appears twice
 * with the same [span].
 */
public sealed class Node(
    /** The nodes directly below this one. */
    public val parts: List<Node> = emptyList(),
) {
    /** The part of the query that this node comes from. */
    public abstract val span: Span

    /** Number of nodes that the parsed line has to write for this one. */
    internal val weight: Int = 1 + parts.sumOf { it.weight }

    /** Number of nodes on the longest way down from this one. */
    internal val height: Int = 1 + (parts.maxOfOrNull { it.height } ?: 0)
}

/** A plain number. */
public data class NumberLiteral(
    val value: BigDecimal,
    /** The digits as written, with `.` as the decimal separator and without groups; `null` if there are none. */
    val written: String?,
    override val span: Span,
) : Node()

/** A mathematical constant. */
public data class ConstantValue(val constant: Constant, override val span: Span) : Node()

public enum class Constant {
    Pi,

    /** Two pi. */
    Tau,
    E,

    /** The golden ratio. */
    Phi,
    ImaginaryUnit,
    Infinity,
}

/** A [magnitude] of a [unit]. */
public data class Quantity(val magnitude: Node, val unit: UnitExpression, override val span: Span) :
    Node(
        listOf(magnitude),
    )

/** Whether this is a number that is only divided by units, as in `5/unit`. */
internal val Node.isNumberPerUnit: Boolean get() = this is Quantity && unit.factors.all { it.exponent < 0 }

/** The same where the first unit is written as its length. After a product, `/(12 bloops)` divides all of it. */
internal val Node.isNumberPerLength: Boolean
    get() = this is Quantity && isNumberPerUnit && unit.factors.first().unit.statedLength?.isWholeName == true

/** Whether this is one of a unit whose name is only a length, such as the `12 bloops` that make a zork. */
internal val Quantity.isLength: Boolean
    get() = unit.factors.singleOrNull()?.takeIf { it.exponent == 1 }?.unit?.statedLength?.isWholeName == true

/** A calculated [value] for each one of a [unit], all exponents of which are negative. */
public data class PerUnit(val value: Node, val unit: UnitExpression, override val span: Span) : Node(listOf(value))

/** A [magnitude] of hundredths. */
public data class Percent(
    val magnitude: Node,
    override val span: Span,
    /** The percentage that a discount takes away, if the magnitude is what it leaves. */
    val discount: Percent? = null,
) : Node(listOf(magnitude))

public data class Negate(val operand: Node, override val span: Span) : Node(listOf(operand))

/** The product of the [operand] and all smaller numbers above zero, each less than the one before it by the [step]. */
public data class Factorial(val operand: Node, override val span: Span, val step: Int = 1) : Node(listOf(operand))

/** An arithmetic operation. The left side may be a moment, the right side may be a duration to add to it. */
public data class Binary(val operator: Operator, val left: Node, val right: Node, override val span: Span) :
    Node(
        listOf(left, right),
    )

/** What stands after the last sign. */
internal tailrec fun Node.lastOperand(): Node = if (this is Binary) right.lastOperand() else this

public enum class Operator { Add, Subtract, Multiply, Divide, Power }

/** A function applied to one or more [arguments]. */
public data class Call(
    val function: MathFunction,
    val arguments: List<Node>,
    override val span: Span,
    /** The unit that the user prefers for the angle that an inverse function returns. */
    val angle: UnitFactor? = null,
) : Node(arguments)

/** A calendar date. As a moment it is the start of the day in the zone of the user. */
public data class DateValue(val date: LocalDate, override val span: Span) : Node()

/**
 * A time of day without a date.
 *
 * In a finished tree it only appears in the difference of two of them, and its [zone] is `null`. Everywhere
 * else the parser has replaced it by a [Moment].
 */
public data class TimeOfDay(
    val time: LocalTime,
    val zone: NamedZone?,
    override val span: Span,
    /** Whether its word is of a clock that starts to count at another hour, which shows each number twice a day. */
    val isShifted: Boolean = false,
    /** Whether the text shows an hour that only a clock of the whole day has: zero, or one after twelve. */
    val isOfWholeDay: Boolean = false,
) : Node()

/** The moment when the clocks of a [zone] show [dateTime]. A gap or an overlap of the clocks is not resolved here. */
public data class Moment(
    val dateTime: LocalDateTime,
    val zone: NamedZone,
    override val span: Span,
    /** That of the time of day in the text. */
    val isShifted: Boolean = false,
) : Node()

/** The moment that is a number of [seconds] after the Unix epoch. */
public data class Timestamp(val seconds: Node, override val span: Span) : Node(listOf(seconds))

/** A [value] that has to be shown in the form [target]. */
public data class Convert(
    val value: Node,
    val target: Target,
    override val span: Span,
    /** Whether the formula around it only needs the number before the unit of the target. */
    val isNumber: Boolean = false,
) : Node(listOf(value))

/** The units in this tree that the text leaves open, one for each place. */
internal fun Node.openUnits(): List<UnitFactor> {
    val own = when (this) {
        is Quantity -> unit.factors
        is Convert -> (target as? Target.Unit)?.expression?.factors.orEmpty()
        else -> emptyList()
    }
    return (own.filter { it.isOpen } + parts.flatMap { it.openUnits() }).distinctBy { it.span }
}

/** The names in this tree that several places have. */
internal fun Node.ambiguousPlaces(): List<AmbiguousWord> {
    val own = listOfNotNull(namedZone()?.word)
    return (own + parts.flatMap { it.ambiguousPlaces() }).distinctBy { it.span }
}

/** The zone that this node itself names. */
internal fun Node.namedZone(): NamedZone? = when (this) {
    is Moment -> zone
    is TimeOfDay -> zone
    is Convert -> target.place
    else -> null
}

/** A product of powers of units, in the order in which they are written. */
public data class UnitExpression(val factors: List<UnitFactor>)

/** Whether both are the same product of powers in the same order. */
internal fun UnitExpression.hasSameFactorsAs(other: UnitExpression): Boolean =
    factors.map { it.unit to it.exponent } == other.factors.map { it.unit to it.exponent }

/** A power of a [unit]. */
public data class UnitFactor(
    val unit: CatalogUnit,
    /** Never zero; negative for a unit in the denominator. */
    val exponent: Int,
    /**
     * The word that names the unit. One word can stand for several factors. For a unit that [isOpen] this is the place
     * that a choice of the user refers to.
     */
    val span: Span,
    /** Whether the text leaves the unit out and says nothing about it, so that the user may want another one. */
    val isOpen: Boolean = false,
)
