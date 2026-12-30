package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.token.ARGUMENT_SEPARATOR
import net.akazakov.unitcast.parser.core.token.ARROW
import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Call
import net.akazakov.unitcast.parser.core.tree.ConstantValue
import net.akazakov.unitcast.parser.core.tree.Convert
import net.akazakov.unitcast.parser.core.tree.DateValue
import net.akazakov.unitcast.parser.core.tree.Factorial
import net.akazakov.unitcast.parser.core.tree.Moment
import net.akazakov.unitcast.parser.core.tree.Negate
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.NumberLiteral
import net.akazakov.unitcast.parser.core.tree.Operator
import net.akazakov.unitcast.parser.core.tree.PerUnit
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp
import net.akazakov.unitcast.parser.core.tree.isNumberPerUnit
import java.math.BigDecimal

private const val MINUS = "\u2212"

/** Writes one formula. */
internal class FormulaWriter(private val words: FormulaWords, private val locale: LocaleData) {
    private val text = FormulaText(locale.decimalSeparator)

    fun finish(): ParsedLine = text.finish()

    fun write(node: Node) {
        when (node) {
            is NumberLiteral, is ConstantValue, is DateValue, is TimeOfDay, is Moment ->
                text.append(words.leaf(node, locale), node.span)

            is Quantity -> writeQuantity(node)

            is Percent -> writePostfix(node.magnitude, words.percent) { it is NumberLiteral }

            is Factorial -> writePostfix(node.operand, "!") { it.binding == Binding.Atom }

            is Timestamp -> {
                writeMagnitude(node.seconds)
                text.append(" ${words.timestamp}")
            }

            is Negate -> {
                text.append(MINUS)
                // Not everybody knows that the sign comes after the power.
                writeAtLeast(Binding.Unit, node.operand)
            }

            is PerUnit -> {
                writeAtLeast(Binding.Unit, node.value)
                text.append(node.unit, isPlural = false)
            }

            is Binary -> writeBinary(node)

            is Call -> writeCall(node)

            is Convert -> writeConversion(node)
        }
    }

    private fun writeQuantity(node: Quantity) {
        writeMagnitude(node.magnitude)
        val isOne = (node.magnitude as? NumberLiteral)?.value?.compareTo(BigDecimal.ONE) == 0
        if (node.unit.factors.any { it.exponent > 0 }) text.append(" ")
        text.append(node.unit, isPlural = !isOne)
    }

    /** A magnitude is a number or a call, possibly with a sign, or a constant; anything longer needs parentheses. */
    private fun writeMagnitude(node: Node) {
        val unsigned = if (node is Negate) node.operand else node
        val isShort = unsigned is NumberLiteral || unsigned is Call || node is ConstantValue
        if (isShort) write(node) else writeGroup(node)
    }

    private fun writePostfix(operand: Node, postfix: String, isAlone: (Node) -> Boolean) {
        if (isAlone(operand)) write(operand) else writeGroup(operand)
        text.append(postfix)
    }

    private fun writeBinary(node: Binary) {
        val isPower = node.operator == Operator.Power
        val tighter = if (isPower) Binding.Atom else Binding.entries[node.binding.ordinal + 1]
        writeAtLeast(if (isPower) Binding.Atom else node.binding, node.left)
        text.append(node.operator.sign)
        // A sign directly after another sign would be hard to read, and a unit after a slash would divide everything.
        val needsGroup = node.right.binding == Binding.Sign ||
            (node.operator == Operator.Divide && (node.right is PerUnit || node.right.isNumberPerUnit))
        if (needsGroup) writeGroup(node.right) else writeAtLeast(tighter, node.right)
    }

    private fun writeCall(node: Call) {
        val separator = if (locale.decimalSeparator == ARGUMENT_SEPARATOR) ";" else "$ARGUMENT_SEPARATOR"
        text.append("${words.nameOf(node.function)}(")
        node.arguments.forEachIndexed { index, argument ->
            if (index > 0) text.append("$separator ")
            write(argument)
        }
        text.append(")")
    }

    private fun writeConversion(node: Convert) {
        write(node.value)
        text.append(" $ARROW ")
        when (val target = node.target) {
            is Target.Unit -> text.appendTarget(target.expression)
            is Target.Zone -> text.append(target.zone.name)
            is Target.NumberBase -> text.append("${words.numberBase} ${target.radix}")
            Target.Percent -> text.append(words.percent)
            Target.Timestamp -> text.append(words.timestamp)
        }
    }

    private fun writeAtLeast(binding: Binding, node: Node) {
        if (node.binding >= binding) write(node) else writeGroup(node)
    }

    private fun writeGroup(node: Node) {
        text.append("(")
        write(node)
        text.append(")")
    }
}

private val Operator.sign: String
    get() = when (this) {
        Operator.Add -> " + "
        Operator.Subtract -> " $MINUS "
        Operator.Multiply -> " \u00d7 "
        Operator.Divide -> " \u00f7 "
        Operator.Power -> "^"
    }
