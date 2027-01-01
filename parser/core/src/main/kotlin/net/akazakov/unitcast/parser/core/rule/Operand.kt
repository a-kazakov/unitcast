package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.math.BigDecimal

/** A part of the query with one meaning. */
public class Operand(
    public val node: Node,
    public val type: ValueType,
    /**
     * The operands that a rule has joined into this one, for a word whose meaning depends on the whole chain,
     * as in `a by b by c`. Only the rule that sets it reads it.
     */
    public val chain: List<Operand> = emptyList(),
    /** Whether the operand is in parentheses of its own. */
    public val isGrouped: Boolean = false,
    /**
     * Whether the text says that this is the amount for each one of something, as in `5 bloops each`. Nothing can be
     * calculated from it but the total, see [totalOfEach]. Only its sign, a divisor and its unit can still change.
     */
    public val isForEach: Boolean = false,
    /** Readings of the same text with a smaller number come before this one. */
    internal val lateness: Int = 0,
) {
    internal val isFallback: Boolean get() = lateness > 0

    /** The same as an amount for each one of something. */
    public fun forEach(): Operand = Operand(node, type, chain, isGrouped, isForEach = true, lateness = lateness)

    internal fun grouped(): Operand = Operand(node, type, isGrouped = true, isForEach = isForEach)

    public companion object {
        /** A plain number that the text says without digits, such as a number word. */
        public fun number(value: BigDecimal, span: Span): Operand =
            Operand(NumberLiteral(value, written = null, span), ValueType.Number)
    }
}

/** The result of an operation. */
public sealed interface Outcome {
    /** Continues with an accepted operand; a rejection stays as it is. */
    public fun then(next: (Operand) -> Outcome): Outcome = when (this) {
        is Accepted -> next(operand)
        is Rejected -> this
    }

    /**
     * The same result, but every other meaning that the same text has with other readings comes before it, and an
     * [isUnlikely] one ranks behind other fallbacks too.
     */
    public fun asFallback(isUnlikely: Boolean = false): Outcome = then {
        Accepted(Operand(it.node, it.type, it.chain, it.isGrouped, it.isForEach, lateness = if (isUnlikely) 2 else 1))
    }

    public class Accepted(public val operand: Operand) : Outcome

    public class Rejected(public val reason: Reason) : Outcome
}

/** A unit as the query writes it, without a number. */
public class WrittenUnit internal constructor(
    public val expression: UnitExpression,
    /** A number that the word for the unit contains; usually one. */
    internal val count: BigDecimal,
    /** Whether the word only means this unit next to a quantity of the same dimension. */
    internal val isPart: Boolean = false,
    public val singular: UnitSpelling.Singular? = null,
) {
    /** The type of a quantity of this unit. */
    public val type: ValueType = expression.valueType().let { if (isPart) it.asPart() else it }

    /** Whether the word itself says how many units it means. */
    public val hasOwnCount: Boolean get() = count.compareTo(BigDecimal.ONE) != 0

    /** The unit as the form of an answer, or `null` if its word contains a number, which no answer can show. */
    public fun toTarget(): Target.Unit? = Target.Unit(expression).takeIf { !hasOwnCount }
}
