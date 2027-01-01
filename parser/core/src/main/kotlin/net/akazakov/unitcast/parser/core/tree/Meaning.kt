package net.akazakov.unitcast.parser.core.tree

import net.akazakov.unitcast.parser.core.Fraction

/**
 * Whether two trees say the same thing, whatever their spans and notation are.
 *
 * - Plain numbers are compared by value, so `1/2`, `0.5` and `1 - 0.5` are equal.
 * - A product is a coefficient and a list of factors, however it is grouped. A minus is part of the coefficient.
 * - The order of the terms of a sum matters, because adding calendar durations to a date is not commutative.
 */
public fun Node.hasSameMeaningAs(other: Node): Boolean = this === other || toForm() == other.toForm()

/** A tree without spans, notation and grouping. */
private sealed interface Form {
    data class Number(val value: Fraction) : Form

    data class Product(val coefficient: Fraction, val factors: List<Factor>) : Form

    data class Measured(val magnitude: Form, val exponents: Map<String, Int>) : Form

    /** An operation that is not simplified; [head] tells which. */
    data class Composite(val head: Any, val parts: List<Form>) : Form

    data class Fixed(val value: Any) : Form
}

private data class Factor(val form: Form, val isDivisor: Boolean)

private enum class Head { Percent, Factorial, Timestamp }

private fun Node.toForm(): Form {
    val number = foldedOrNull()
    return if (number != null) Form.Number(number) else toUnfoldedForm()
}

private fun Node.toUnfoldedForm(): Form = when (this) {
    is NumberLiteral -> Form.Fixed(value)
    is ConstantValue -> Form.Fixed(constant)
    is Percent -> Form.Composite(Head.Percent, listOf(magnitude.toForm()))
    is Factorial -> Form.Composite(Head.Factorial to step, listOf(operand.toForm()))
    is Quantity, is Binary, is PerUnit, is Negate -> operationOf(this)
    is Call -> Form.Composite(function, arguments.map { it.toForm() })
    is DateValue -> Form.Fixed(date)
    is TimeOfDay -> Form.Fixed(time to zone?.id)
    is Moment -> Form.Fixed(dateTime to zone.id)
    is Timestamp -> Form.Composite(Head.Timestamp, listOf(seconds.toForm()))
    is Convert -> Form.Composite(target.toKey() to isNumber, listOf(value.toForm()))
}

private fun operationOf(node: Node): Form = when {
    node is Binary && node.operator != Operator.Multiply && node.operator != Operator.Divide ->
        Form.Composite(node.operator, listOf(node.left.toForm(), node.right.toForm()))

    else -> node.measured() ?: productOf(node)
}

/** An amount in units in the numerator, even if it is divided by others afterwards, or `null`. */
private fun Node.measured(): Form.Measured? = when {
    // The line says `12 bloops` for a zork, and whoever types that means bloops.
    this is Quantity && isLength -> checkNotNull(unit.factors.single().unit.statedLength).let {
        Form.Measured(Form.Number(it.number), mapOf(it.unit.id to 1))
    }

    this is Quantity && !isNumberPerUnit -> Form.Measured(magnitude.toForm(), unit.toExponents())

    this is PerUnit -> value.measured()?.let { amount ->
        val ids = amount.exponents.keys + unit.toExponents().keys
        val exponents = ids.associateWith { (amount.exponents[it] ?: 0) + (unit.toExponents()[it] ?: 0) }
        Form.Measured(amount.magnitude, exponents.filterValues { it != 0 })
    }

    else -> null
}

private fun productOf(node: Node): Form {
    var coefficient = Fraction.One
    val factors = mutableListOf<Factor>()

    fun collect(part: Node, isDivisor: Boolean) {
        val number = part.foldedOrNull()?.takeUnless { isDivisor && it.sign == 0 }
        when {
            number != null -> coefficient = if (isDivisor) coefficient / number else coefficient * number

            part is Binary && (part.operator == Operator.Multiply || part.operator == Operator.Divide) -> {
                collect(part.left, isDivisor)
                collect(part.right, isDivisor != (part.operator == Operator.Divide))
            }

            part is Negate -> {
                coefficient = -coefficient
                collect(part.operand, isDivisor)
            }

            part is PerUnit && part.measured() == null -> {
                collect(part.value, isDivisor)
                factors += Factor(Form.Measured(Form.Number(Fraction.One), part.unit.toDivisors()), !isDivisor)
            }

            part is Quantity && part.isNumberPerUnit -> {
                collect(part.magnitude, isDivisor)
                factors += Factor(Form.Measured(Form.Number(Fraction.One), part.unit.toDivisors()), !isDivisor)
            }

            else -> factors += Factor(part.toForm(), isDivisor)
        }
    }
    collect(node, isDivisor = false)
    return Form.Product(coefficient, factors)
}

private fun UnitExpression.toExponents(): Map<String, Int> =
    factors.groupingBy { it.unit.id }.fold(0) { sum, factor -> sum + factor.exponent }.filterValues { it != 0 }

/** The units that something is divided by, with positive exponents. */
private fun UnitExpression.toDivisors(): Map<String, Int> = toExponents().mapValues { -it.value }

private fun Target.toKey(): Any = when (this) {
    is Target.Unit -> expression.toExponents()
    is Target.Units -> expressions.map { it.toExponents() }.toSet()
    is Target.Zone -> zone.id
    is Target.Day -> Target.Day() to zone?.id
    is Target.NumberBase -> radix
    is Target.Written, Target.Percent, Target.Timestamp -> this
}
