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
import java.math.BigDecimal

/** An exponent of a quantity decides about its dimension, so it has to be a number of a reasonable length. */
private const val MAX_EXPONENT_DIGITS = 1000

/**
 * The operations that rules and the grammar build trees with. Each one checks the types of its operands and
 * rejects what has no meaning; none of them calculates.
 */
public class Algebra internal constructor(private val moments: MomentAlgebra, private val angles: OpenAngles) {
    public fun add(left: Operand, right: Operand): Outcome = when {
        left.type.isMoment || right.type.isMoment -> moments.add(left, right)
        !left.type.fits(right.type) -> incompatible
        else -> angles.combined(Operator.Add, left, right, ::sumType)
    }

    public fun subtract(left: Operand, right: Operand): Outcome = when {
        left.type.isMoment || right.type.isMoment -> moments.subtract(left, right)
        !left.type.fits(right.type) -> incompatible
        else -> angles.combined(Operator.Subtract, left, right, ::sumType)
    }

    public fun multiply(left: Operand, right: Operand): Outcome = when {
        !left.type.hasMultiples || !right.type.hasMultiples -> incompatible

        else ->
            rateType(left, right, right.type)?.let { accepted(Operator.Multiply, left, right, it) }
                ?: angles.combined(Operator.Multiply, left, right, ::productType)
    }

    public fun divide(left: Operand, right: Operand): Outcome = when {
        !left.type.hasMultiples || !right.type.hasMultiples -> incompatible

        else ->
            rateType(left, right, right.type.power(-Fraction.One))?.let { accepted(Operator.Divide, left, right, it) }
                ?: angles.combined(Operator.Divide, left, right, ::quotientType)
    }

    public fun power(left: Operand, right: Operand): Outcome {
        val (base, exponent) = angles.operands(Operator.Power, left, right)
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
            operand.type.isMoment || operand.type.hasArbitraryZero -> null
            else -> Negate(node, span)
        }
        return negated?.let { Outcome.Accepted(Operand(it, operand.type, isForEach = operand.isForEach)) }
            ?: incompatible
    }

    /** A number of units. The angle that a function returns has a unit already, so another one converts it. */
    public fun quantity(magnitude: Operand, unit: WrittenUnit): Outcome {
        val target = unit.toTarget()
        val isDivision = unit.expression.factors.none { it.exponent > 0 }
        return when {
            !magnitude.type.isAngle -> quantityOf(magnitude.node, unit)
            target == null || unit.isPart || !unit.type.dimension.isNone || isDivision -> incompatible
            else -> convert(magnitude, target, magnitude.node.span.union(unit.expression.factors.last().span))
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
            !value.type.isAmount || divisors.factors.any { it.exponent > 0 } -> null
            node is Quantity -> Quantity(node.magnitude, UnitExpression(node.unit.factors + divisors.factors), span)
            value.type.kind == ValueType.Kind.Number && value.type.dimension.isNone -> Quantity(node, divisors, span)
            !value.type.hasMultiples -> null
            node is PerUnit -> PerUnit(node.value, UnitExpression(node.unit.factors + divisors.factors), span)
            else -> PerUnit(node, divisors, span)
        }
        val quotient = quotientType(value.type, divisors.valueType().power(-Fraction.One))
        val type = if (quotient.isRatio) quotient.asQuantity() else quotient
        return rate?.let { Outcome.Accepted(Operand(it, type, isForEach = value.isForEach)) } ?: incompatible
    }

    /**
     * Shows a [value] in the form [target]. A dimension may also be converted into its inverse. A unit that fits what
     * the value has above the line keeps the units below it, unless another reading fits as it is. Several units share
     * the value, so none of them can have a zero of its own.
     * The [span] covers the value and the words for the target.
     */
    public fun convert(value: Operand, target: Target, span: Span): Outcome = when (target) {
        is Target.Unit -> angles.convert(value, listOf(target.expression), span)

        is Target.Units -> angles.convert(value, target.expressions, span)

        is Target.Zone, is Target.Day, Target.Timestamp -> moments.show(value, target, span)

        Target.Percent -> converted(Convert(angles.number(value).node, target, span), value.type, ValueType.Percent) {
            it.dimension.isNone && it.isAmount
        }

        is Target.NumberBase, is Target.Written -> converted(
            Convert(angles.number(value).node, target, span),
            value.type,
            ValueType.Number,
        ) {
            it.isPlain || it.isAngle
        }
    }.let { shown -> if (value.isForEach) shown.then { Outcome.Accepted(it.forEach()) } else shown }

    /**
     * The [base] increased or decreased by an [amount]. If only the amount is a percentage, it is a part of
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

private fun OpenAngles.combined(
    operator: Operator,
    left: Operand,
    right: Operand,
    typeOf: (ValueType, ValueType) -> ValueType,
): Outcome {
    val (first, second) = operands(operator, left, right)
    return accepted(operator, first, second, typeOf(first.type, second.type))
}

/** The [value] in one unit or in several. A plain number is an angle if the first of the [units] measures angles. */
private fun OpenAngles.convert(value: Operand, units: List<UnitExpression>, span: Span): Outcome {
    val first = units.first()
    val isAngle = value.type.isPlain && first.valueType().isAngular
    val amount = if (isAngle) angle(value, without = units.flatMap { it.factors }.map { it.unit }.toSet()) else value
    val shown = units.map { it.over(amount) }
    val types = shown.map { it.valueType() }
    val type = types.first()
    val target = if (shown.size == 1) Target.Unit(shown.first()) else Target.Units(shown)
    val result = if (type.isAngular) ValueType.Angle else type
    return converted(Convert(amount.node, target, span), amount.type, result) { from ->
        val isInverse = shown.size == 1 && from.dimension == type.dimension.inverse()
        val haveShares = shown.size == 1 || types.all { it.hasMultiples }
        from.isAmount && haveShares && (isInverse || types.all { it.dimension == from.dimension })
    }
}

private fun quantityOf(number: Node, unit: WrittenUnit): Outcome {
    val count = NumberLiteral(unit.count, written = null, span = unit.expression.factors.first().span)
    val total = when {
        unit.count.compareTo(BigDecimal.ONE) == 0 -> number
        number is NumberLiteral -> number.copy(value = number.value * unit.count, written = null)
        else -> Binary(Operator.Multiply, number, count, number.span)
    }
    val span = unit.expression.factors.fold(number.span) { covered, factor -> covered.union(factor.span) }
    return Outcome.Accepted(Operand(Quantity(total, unit.expression, span), unit.type))
}

/**
 * This unit over what the [value] has below the line, if it measures what the value has above the line. A multiple such
 * as 30 blips stands at the end, where its number belongs to nothing else.
 */
private fun UnitExpression.over(value: Operand): UnitExpression {
    val quotient = UnitExpression((factors + value.node.divisors()).sortedBy { !it.unit.isSingle })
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

/** Whether something can be so many times this. */
internal val ValueType.hasMultiples: Boolean get() = isAmount && !hasArbitraryZero

private fun accepted(operator: Operator, left: Operand, right: Operand, type: ValueType): Outcome {
    val node = Binary(operator, left.node, right.node, left.node.span.union(right.node.span))
    return Outcome.Accepted(Operand(node, type, isForEach = left.isForEach || right.isForEach))
}

internal val incompatible: Outcome = Outcome.Rejected(Reason.IncompatibleUnits)

private fun Node.negated(sign: Span): Node = Negate(this, sign.union(span))
