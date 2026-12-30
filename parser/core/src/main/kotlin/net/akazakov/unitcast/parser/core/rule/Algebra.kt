package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.parser.core.tree.divisors
import net.akazakov.unitcast.parser.core.tree.foldedOrNull
import net.akazakov.unitcast.parser.core.tree.hasSameFactorsAs
import net.akazakov.unitcast.parser.core.tree.simplified
import net.akazakov.unitcast.parser.core.tree.writtenFactors
import java.math.BigDecimal

/** An exponent of a quantity determines its dimension, so it has to be a number of a reasonable length. */
private const val MAX_EXPONENT_DIGITS = 1000

/**
 * The operations that rules and the grammar build trees with. Each one checks the types of its operands and
 * rejects what has no meaning; none of them calculates.
 */
public class Algebra internal constructor(private val moments: MomentAlgebra) {
    public fun add(left: Operand, right: Operand): Outcome = when {
        left.type.isMoment || right.type.isMoment -> moments.add(left, right)
        left.type.dimension != right.type.dimension -> incompatible
        else -> accepted(Operator.Add, left, right, sumType(left, right))
    }

    public fun subtract(left: Operand, right: Operand): Outcome = when {
        left.type.isMoment || right.type.isMoment -> moments.subtract(left, right)
        left.type.dimension != right.type.dimension -> incompatible
        else -> accepted(Operator.Subtract, left, right, sumType(left, right))
    }

    public fun multiply(left: Operand, right: Operand): Outcome = when {
        !left.type.hasMultiples || !right.type.hasMultiples -> incompatible

        else -> accepted(
            Operator.Multiply,
            left,
            right,
            rateType(left, right, right.type) ?: productType(left.type, right.type),
        )
    }

    public fun divide(left: Operand, right: Operand): Outcome = when {
        !left.type.hasMultiples || !right.type.hasMultiples -> incompatible

        else -> {
            val inverse = right.type.power(-Fraction.One)
            accepted(
                Operator.Divide,
                left,
                right,
                rateType(left, right, inverse) ?: quotientType(left.type, right.type),
            )
        }
    }

    public fun power(base: Operand, exponent: Operand): Outcome {
        val number = exponent.node.takeIf { exponent.type.isPlain }?.foldedOrNull(MAX_EXPONENT_DIGITS)
        return when {
            !base.type.hasMultiples || !exponent.type.isPlain -> incompatible
            base.type.isPlain -> accepted(Operator.Power, base, exponent, ValueType.Number)
            number == null -> incompatible
            else -> accepted(Operator.Power, base, exponent, base.type.power(number))
        }
    }

    /** The opposite of an amount, with its [sign]. The sign of a quantity belongs to its magnitude. */
    public fun negate(operand: Operand, sign: Span): Outcome {
        val node = operand.node
        val span = sign.union(node.span)
        val negated = when {
            node is Quantity -> node.copy(magnitude = node.magnitude.negated(sign), span = span)
            node is Timestamp -> node.copy(seconds = node.seconds.negated(sign), span = span)
            !operand.type.hasMultiples -> null
            else -> Negate(node, span)
        }
        return negated?.let { Outcome.Accepted(Operand(it, operand.type)) } ?: incompatible
    }

    /** A number of units. The angle that a function returns has a unit already, so another one converts it. */
    public fun quantity(magnitude: Operand, unit: WrittenUnit): Outcome {
        val angle = magnitude.node as? Quantity
        val target = unit.toTarget()
        return when {
            angle == null -> quantityOf(magnitude, unit, magnitude.node)
            angle.unit.begins(unit.expression) -> quantityOf(magnitude, unit, angle.magnitude)
            target == null || !unit.type.dimension.isNone -> incompatible
            else -> convert(magnitude, target, angle.span.union(unit.expression.factors.last().span))
        }
    }

    /** A [number] of a [unit] that the text leaves out. */
    public fun quantity(number: Operand, unit: CatalogUnit): Outcome {
        val expression = UnitExpression(listOf(UnitFactor(unit, exponent = 1, number.node.span)))
        return quantity(number, WrittenUnit(expression, BigDecimal.ONE))
    }

    /** A [value] for each one of the [divisors] after a slash, all exponents of which have to be negative. */
    public fun perUnit(value: Operand, divisors: UnitExpression): Outcome {
        val node = value.node
        val span = divisors.factors.fold(node.span) { covered, factor -> covered.union(factor.span) }
        val rate = when {
            value.type.isMoment || divisors.factors.any { it.exponent > 0 } -> null
            node is Quantity -> Quantity(node.magnitude, UnitExpression(node.unit.factors + divisors.factors), span)
            value.type.kind == ValueType.Kind.Number && value.type.dimension.isNone -> Quantity(node, divisors, span)
            !value.type.hasMultiples -> null
            node is PerUnit -> PerUnit(node.value, UnitExpression(node.unit.factors + divisors.factors), span)
            else -> PerUnit(node, divisors, span)
        }
        val quotient = quotientType(value.type, divisors.valueType().power(-Fraction.One))
        val type = if (quotient.isRatio) quotient.asQuantity() else quotient
        return rate?.let { Outcome.Accepted(Operand(it, type)) } ?: incompatible
    }

    /**
     * Shows a [value] in the form [target]. A dimension may also be converted into its inverse. A unit that fits what
     * the value has in the numerator keeps the units below it, unless another reading fits as it is.
     * The [span] covers the value and the words for the target.
     */
    public fun convert(value: Operand, target: Target, span: Span): Outcome = when (target) {
        is Target.Unit -> {
            val shown = target.expression.over(value)
            val type = shown.valueType()
            val outcome = converted(Convert(value.node, Target.Unit(shown), span), value.type, type) {
                !it.isMoment && (it.dimension == type.dimension || it.dimension == type.dimension.inverse())
            }
            if (shown.factors.size > target.expression.factors.size) outcome.asFallback() else outcome
        }

        is Target.Zone, Target.Timestamp -> moments.convert(value, target, span)

        Target.Percent -> converted(Convert(value.node, target, span), value.type, ValueType.Percent) {
            it.isPlain || (it.kind == ValueType.Kind.Quantity && it.dimension.isNone)
        }

        is Target.NumberBase -> converted(Convert(value.node, target, span), value.type, ValueType.Number) {
            it.isPlain
        }
    }

    /**
     * The [base] increased or decreased by an [amount]. If only the amount is a percentage, it is a fraction of
     * the base. The [operator] is an addition or a subtraction.
     */
    public fun change(base: Operand, amount: Operand, operator: Operator): Outcome {
        require(operator == Operator.Add || operator == Operator.Subtract) { "$operator changes no value" }
        val isPart = amount.type.kind == ValueType.Kind.Percent && base.type.kind != ValueType.Kind.Percent
        return when {
            base.type.isMoment || amount.type.isMoment -> incompatible

            isPart && !base.type.hasMultiples -> incompatible

            isPart -> {
                val part = Binary(Operator.Multiply, amount.node, base.node, amount.node.span.union(base.node.span))
                accepted(operator, base, Operand(part, base.type), base.type)
            }

            operator == Operator.Add -> add(base, amount)

            else -> subtract(base, amount)
        }
    }
}

private fun quantityOf(magnitude: Operand, unit: WrittenUnit, number: Node): Outcome {
    val count = NumberLiteral(unit.count, written = null, span = unit.expression.factors.first().span)
    val total = when {
        unit.count.compareTo(BigDecimal.ONE) == 0 -> number
        number is NumberLiteral -> number.copy(value = number.value * unit.count, written = null)
        else -> Binary(Operator.Multiply, number, count, number.span)
    }
    val span = unit.expression.factors.fold(number.span) { covered, factor -> covered.union(factor.span) }
    val type = if (number === magnitude.node || !unit.type.dimension.isNone) unit.type else magnitude.type
    return Outcome.Accepted(Operand(Quantity(total, unit.expression, span), type))
}

/** This unit over what the [value] has in the denominator, if it measures what the value has in the numerator. */
private fun UnitExpression.over(value: Operand): UnitExpression {
    val quotient = UnitExpression(factors + value.node.divisors())
    val isAbove = factors.all { it.exponent > 0 } &&
        valueType().dimension == value.type.numerators.fold(Dimension.None, Dimension::times)
    return if (isAbove && quotient.valueType().dimension == value.type.dimension) quotient else this
}

private inline fun converted(
    conversion: Convert,
    from: ValueType,
    to: ValueType,
    isPossible: (ValueType) -> Boolean,
): Outcome = if (isPossible(from)) Outcome.Accepted(Operand(conversion, to)) else incompatible

/** Whether something can be a multiple of this. */
internal val ValueType.hasMultiples: Boolean get() = !isMoment && !hasArbitraryZero

/** A number of hundredths keeps its type only among its kind. */
private fun sumType(left: Operand, right: Operand): ValueType =
    if (left.type.kind == ValueType.Kind.Percent) right.type else left.type

/**
 * The type of the product of two rates that share a dimension both ways, or else `null`. Only equal units
 * cancel: `5 blips/zork` times `6 zorklets/blip` is a number of zorklets for each zork. The [factor] is the type of the
 * right side, or of its inverse in a quotient.
 */
private fun rateType(left: Operand, right: Operand, factor: ValueType): ValueType? {
    val isCrossed = left.type.denominators.any { it in factor.numerators } &&
        left.type.numerators.any { it in factor.denominators }
    val sign = if (factor === right.type) 1 else -1
    val units = right.node.writtenFactors().map { it.copy(exponent = sign * it.exponent) }
    val written = UnitExpression((left.node.writtenFactors() + units).simplified()).valueType()
    val dimension = left.type.dimension * factor.dimension
    return ValueType.rate(dimension, written.numerators, written.denominators)
        .takeIf { isCrossed && written.dimension == dimension }
}

private fun productType(left: ValueType, right: ValueType): ValueType = when {
    left.isPlain && right.isPlain && !left.isRatio && !right.isRatio -> ValueType.Number

    right.isPlain && !right.isRatio -> left

    left.isPlain && !left.isRatio -> right

    // A ratio only scales the other side, which stays the rate that its unit implies.
    right.isRatio && left.impliedRate != null -> left

    left.isRatio && right.impliedRate != null -> right

    else -> left * right
}

private fun quotientType(left: ValueType, right: ValueType): ValueType = when {
    right.isPlain && !right.isRatio -> productType(left, right)
    else -> productType(left, right.power(-Fraction.One)).keeping(left, right)
}

private fun accepted(operator: Operator, left: Operand, right: Operand, type: ValueType): Outcome =
    Outcome.Accepted(Operand(Binary(operator, left.node, right.node, left.node.span.union(right.node.span)), type))

internal val incompatible: Outcome = Outcome.Rejected(Reason.IncompatibleUnits)

/** Whether the [longer] unit starts with this one. */
private fun UnitExpression.begins(longer: UnitExpression): Boolean =
    hasSameFactorsAs(UnitExpression(longer.factors.take(factors.size)))

private fun Node.negated(sign: Span): Node = Negate(this, sign.union(span))
