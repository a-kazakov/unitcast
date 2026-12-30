package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.rule.hasMultiples
import net.akazakov.unitcast.parser.core.rule.incompatible
import net.akazakov.unitcast.parser.core.rule.power
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.parser.core.tree.hasSameFactorsAs
import java.math.BigDecimal

/** Checks the arguments of functions against their signatures. */
internal class FunctionCalls(
    /** The unit of a plain number where a function needs an angle. */
    private val angle: CatalogUnit,
) {
    fun call(function: MathFunction, arguments: List<Operand>, span: Span): Outcome {
        val signature = function.signature
        val arity = signature.arity
        val type = if (arguments.any { it.type.isMoment }) null else resultType(signature, arguments.map { it.type })
        return when {
            arity != null && arity != arguments.size -> Outcome.Rejected(Reason.Syntax)

            type == null -> incompatible

            else -> {
                val nodes = arguments.map { (if (signature is Signature.Angle) it.asAngle() else it).node }
                val result = Operand(Call(function, nodes, span), type)
                Outcome.Accepted(if (signature is Signature.ToAngle) result.asAngle() else result)
            }
        }
    }

    /** The type of the result, or `null` if the dimensions of the arguments do not fit. */
    private fun resultType(signature: Signature, arguments: List<ValueType>): ValueType? {
        val first = arguments.first()
        return when (signature) {
            is Signature.Plain, Signature.Angle, Signature.ToAngle -> ValueType.Number.takeIf {
                arguments.all { it.dimension.isNone }
            }

            is Signature.Root -> when {
                first.isPlain -> ValueType.Number
                first.hasMultiples -> first.power(Fraction.of(1, signature.degree))
                else -> null
            }

            is Signature.SameDimension -> commonType(arguments).takeIf {
                arguments.all { it.dimension == first.dimension }
            }
        }
    }

    private fun commonType(types: List<ValueType>): ValueType =
        if (types.all { it.kind == types.first().kind }) types.first() else ValueType.Number

    private fun Operand.asAngle(): Operand {
        val unit = UnitExpression(listOf(UnitFactor(angle, exponent = 1, node.span)))
        val one = NumberLiteral(BigDecimal.ONE, written = null, node.span)
        return when (type.kind) {
            ValueType.Kind.Number if node is Quantity && node.unit.hasSameFactorsAs(unit) -> this

            ValueType.Kind.Number -> Operand(Quantity(node, unit, node.span), type)

            // A quantity of a percentage cannot be written.
            ValueType.Kind.Percent ->
                Operand(Binary(Operator.Multiply, node, Quantity(one, unit, node.span), node.span), type)

            else -> this
        }
    }
}
