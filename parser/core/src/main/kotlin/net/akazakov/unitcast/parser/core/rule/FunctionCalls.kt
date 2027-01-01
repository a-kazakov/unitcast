package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Reason
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.token.FunctionWord
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.MathFunction
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Signature
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import java.math.BigDecimal

/** Checks the arguments of functions against their signatures. */
public class FunctionCalls internal constructor(private val algebra: Algebra, private val angles: OpenAngles) {
    /** The value of the function that a [word] of the text names. */
    internal fun call(word: FunctionWord, arguments: List<Operand>, span: Span): Outcome =
        if (word.takes(arguments.size)) {
            val missing = word.lastArgument.takeIf { arguments.size != word.function.signature.arity }
            call(word.function, arguments + listOfNotNull(missing), span, word.span)
        } else {
            Outcome.Rejected(Reason.Syntax)
        }

    /** The value of a [function], whose signature has to allow this number of [arguments]. */
    public fun call(function: MathFunction, arguments: List<Operand>, span: Span): Outcome =
        call(function, arguments, span, name = span)

    private fun call(function: MathFunction, arguments: List<Operand>, span: Span, name: Span): Outcome {
        val signature = function.signature
        val operands = when (signature) {
            Signature.Angle -> arguments.map { if (it.type.isPlain) angles.angle(it, place = name) else it }
            is Signature.SameDimension if signature.countsUnits -> arguments.map(angles::stated)
            is Signature.SameDimension, Signature.Square -> angles.alike(arguments)
            else -> arguments.map(angles::number)
        }
        val type = if (arguments.any { !it.type.isAmount || it.isForEach }) null else resultType(signature, operands)
        val angle = if (signature == Signature.ToAngle) angles.unitAt(name) else null
        val call = Call(function, operands.map { it.node }, span, angle)
        return if (type == null) incompatible else Outcome.Accepted(Operand(call, type))
    }

    /** The type of the result, or `null` if the dimensions of the arguments do not fit. */
    private fun resultType(signature: Signature, arguments: List<Operand>): ValueType? {
        val first = arguments.first().type
        val types = arguments.map { it.type }
        return when (signature) {
            is Signature.Plain, Signature.Angle -> ValueType.Number.takeIf { types.all { it.dimension.isNone } }

            Signature.ToAngle -> ValueType.Angle.takeIf { types.all { it.dimension.isNone } }

            is Signature.Root -> when {
                first.isPlain -> ValueType.Number
                first.hasMultiples -> first.power(Fraction.of(1, signature.degree))
                else -> null
            }

            is Signature.SameDimension -> commonType(types)

            Signature.Square -> commonType(types)?.let { if (it.isPlain) it else it.power(Fraction.of(2)) }

            Signature.Power -> typeOf(algebra.power(arguments.first(), arguments.last()))

            Signature.AnyRoot -> typeOf(algebra.power(arguments.first(), inverse(arguments.last())))
        }
    }

    private fun commonType(types: List<ValueType>): ValueType? = when {
        types.any { it.dimension != types.first().dimension } -> null
        types.all { it.kind == types.first().kind } -> types.first()
        types.none { it.isPlain } -> types.first { !it.isAngle }
        else -> ValueType.Number
    }

    private fun typeOf(outcome: Outcome): ValueType? = (outcome as? Outcome.Accepted)?.operand?.type

    /** One divided by a number, for the type of a root. */
    private fun inverse(operand: Operand): Operand {
        val one = Operand.number(BigDecimal.ONE, operand.node.span).node
        return Operand(Binary(Operator.Divide, one, operand.node, operand.node.span), operand.type)
    }
}
