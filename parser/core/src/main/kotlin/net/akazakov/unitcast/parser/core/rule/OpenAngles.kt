package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.ReadingChoice
import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.AngleUnits
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.token.Priorities
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.parser.core.tree.unit
import net.akazakov.unitcast.parser.core.tree.unitFactors
import java.math.BigDecimal

/**
 * The units of angles that the text leaves open: a plain number where only an angle has a meaning, such as in a sine,
 * and the angle that an inverse function returns where the formula needs a plain number.
 *
 * Like the readings of a word, such a unit is the one that the user has picked for its place, or else the one that the
 * place had when the user [saw][seen] the query before, or else the one that the user prefers, or else the first of the
 * catalog. Next to one of the [circular] constants it is always the unit that they count, and next to a written angle
 * the unit of that angle, whatever the user prefers.
 */
internal class OpenAngles(
    val units: AngleUnits,
    private val circular: Set<Constant>,
    private val choices: List<ReadingChoice>,
    private val seen: List<ReadingChoice>,
    priorities: Priorities,
) {
    /** What an open unit can be, the best one first. */
    val ranked: List<CatalogUnit> =
        Score.ranked(units.all) { priorities.habits[UnitReading(it)] ?: 0.0 }

    /**
     * The unit at the [place] of an angle whose number is, or stands next to, the [node], and next to an angle with the
     * unit [like]. The units [without] an effect there come last, unless a constant asks for one.
     */
    fun unitAt(
        place: Span,
        node: Node? = null,
        without: Set<CatalogUnit> = emptySet(),
        like: CatalogUnit? = null,
    ): UnitFactor {
        val circle = units.circular.takeIf { node?.isCircular() == true }
        val ordered = listOfNotNull(like?.takeIf { it in ranked }, seen.unitAt(place)) + ranked
        val likely = ordered.firstOrNull { unit -> without.none { units.areSame(it, unit) } } ?: ranked.first()
        return UnitFactor(choices.unitAt(place) ?: circle ?: likely, exponent = 1, place, isOpen = true)
    }

    private fun List<ReadingChoice>.unitAt(place: Span): CatalogUnit? =
        firstOrNull { it.span == place }?.let { choice -> units.all.find { UnitReading(it) == choice.reading } }

    /**
     * The angle that a plain [number] is where nothing else has a meaning. Its unit belongs to the [place], or else
     * directly behind the number.
     */
    fun angle(
        number: Operand,
        place: Span? = null,
        without: Set<CatalogUnit> = emptySet(),
        like: CatalogUnit? = null,
    ): Operand {
        val node = number.node
        val end = Span(node.span.end, node.span.end)
        val unit = UnitExpression(listOf(unitAt(place ?: end, node, without, like)))
        val angle = if (number.type.kind == ValueType.Kind.Percent) {
            // A quantity of a percentage cannot be written.
            val one = Quantity(NumberLiteral(BigDecimal.ONE, written = null, node.span), unit, node.span)
            Binary(Operator.Multiply, node, one, node.span)
        } else {
            Quantity(node, unit, node.span)
        }
        return Operand(angle, unit.valueType())
    }

    /** The [operands] of an operation on amounts of one kind. Next to a written angle a plain number is one, too. */
    fun alike(operands: List<Operand>): List<Operand> = when {
        operands.any { it.type.isAngular } -> {
            val unit = operands.firstNotNullOfOrNull { it.node.writtenUnit() }
            operands.map { if (it.type.isPlain) angle(it, like = unit) else it }
        }

        operands.any { it.type.isPlain } -> {
            val circle = operands.find { it.countsAngle() }?.node
            operands.map { number(it, next = circle) }
        }

        else -> operands
    }

    /** The [operand], as a number if it is an angle. The unit may depend on the node [next] to it. */
    fun number(operand: Operand, next: Node? = null): Operand = if (operand.type.isAngle) {
        Operand(operand.node.inUnits(isNumber = true) { unitAt(it, next) }, ValueType.Number)
    } else {
        operand
    }

    /** The [operand] with the unit of its angles written down, for an operation that depends on it. */
    fun stated(operand: Operand): Operand = if (operand.type.isPlain) {
        operand
    } else {
        val unit = operand.node.writtenUnit()
        Operand(operand.node.inUnits(isNumber = false) { unitAt(it, like = unit) }, operand.type)
    }

    /** Both sides of an operation, as numbers if it does not work with an angle. */
    fun operands(operator: Operator, left: Operand, right: Operand): Pair<Operand, Operand> {
        val hasAngle = left.type.isAngle || right.type.isAngle
        val isSum = operator == Operator.Add || operator == Operator.Subtract
        return if (isSum) {
            alike(listOf(left, right)).let { (first, second) -> first to second }
        } else if (hasAngle && !keepsAngle(operator, left, right)) {
            number(left, right.node) to number(right, left.node)
        } else {
            left to right
        }
    }

    /**
     * An angle can be multiplied and divided. Its product with a quantity and the ratio of two
     * angles are the same in every unit of angles.
     */
    private fun keepsAngle(operator: Operator, left: Operand, right: Operand): Boolean = when (operator) {
        Operator.Multiply -> left.type.isAngle != right.type.isAngle && !left.countsAngle() && !right.countsAngle()
        Operator.Divide -> if (left.type.isAngle) !right.countsAngle() else !left.type.isPlain
        else -> false
    }

    private fun Operand.countsAngle(): Boolean = type.isPlain && node.isCircular()

    private fun Node.isCircular(): Boolean = when (this) {
        is ConstantValue -> constant in circular
        is Negate -> operand.isCircular()
        is Binary -> left.isCircular() || right.isCircular()
        else -> false
    }

    /**
     * The same with a [unit] for each angle that a function returns, or with its [number][isNumber] in this unit. What
     * is a number already stays one.
     */
    private fun Node.inUnits(isNumber: Boolean, unit: (Span) -> UnitFactor): Node = when (this) {
        is Negate -> copy(operand = operand.inUnits(isNumber, unit))

        is Binary -> copy(left = left.inUnits(isNumber, unit), right = right.inUnits(isNumber, unit))

        is PerUnit -> copy(value = value.inUnits(isNumber, unit))

        is Convert if target.unit != null -> copy(isNumber = isNumber || this.isNumber)

        is Call if function.signature == Signature.ToAngle ->
            Convert(this, Target.Unit(UnitExpression(listOf(unit(angle?.span ?: span)))), span, isNumber)

        is Call if function.signature is Signature.SameDimension ->
            copy(arguments = arguments.map { it.inUnits(isNumber, unit) })

        else -> this
    }
}

/**
 * What the [open] unit can be, the best first. Units of the same size are one choice: the one that the query has, or
 * else the best of them.
 */
internal fun OpenAngles.menuOf(open: UnitFactor): AmbiguousWord {
    val chosen = (listOf(open.unit) + ranked).fold(emptyList<CatalogUnit>()) { all, unit ->
        if (all.any { units.areSame(it, unit) }) all else all + unit
    }
    return AmbiguousWord(open.span, UnitReading(open.unit), ranked.filter { it in chosen }.map { UnitReading(it) })
}

/** The unit of an angle in this node, or in one side of a sum. */
private fun Node.writtenUnit(): CatalogUnit? = unitFactors().singleOrNull()?.unit
    ?: (this as? Binary)?.let { left.writtenUnit() ?: right.writtenUnit() }
