package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.token.ARGUMENT_SEPARATOR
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
import net.akazakov.unitcast.parser.core.tree.isLength
import net.akazakov.unitcast.parser.core.tree.isNumberPerLength
import net.akazakov.unitcast.parser.core.tree.isNumberPerUnit
import net.akazakov.unitcast.parser.core.tree.namedZone

private const val MINUS = "\u2212"

/** Writes one formula. */
internal class FormulaWriter(private val words: FormulaWords, private val locale: LocaleData, units: UnitNames) {
    /** Whether the group separator cannot be read, because it would separate the arguments of a function. */
    private var isArgument = false

    private val text = FormulaText(units, words.zones) { locale.withNumbersOf(it, areGrouped = !isArgument) }

    fun finish(): ParsedLine = text.finish()

    fun write(node: Node) {
        when (node) {
            is NumberLiteral ->
                text.append(if (isArgument) words.leaf(node, locale) else words.grouped(node, locale), node.span)

            is ConstantValue, is DateValue, is TimeOfDay, is Moment -> {
                text.append(words.leaf(node, locale), node.span)
                text.append(node.namedZone(), before = " ")
            }

            is Quantity -> writeQuantity(node)

            is Percent -> writePostfix(node.magnitude, words.percent) { it is NumberLiteral }

            is Factorial -> writePostfix(node.operand, "!".repeat(node.step)) {
                // Two signs next to each other are one operator.
                it.binding == Binding.Atom && it !is Factorial
            }

            is Timestamp -> {
                // Like the number of a year, this one has no groups.
                asArguments(true) { writeMagnitude(node.seconds) }
                text.append(" ${words.timestamp}")
            }

            is Negate -> {
                text.append(MINUS)
                // Not everybody knows that the sign comes after the power.
                writeAtLeast(Binding.Unit, node.operand)
            }

            is PerUnit -> {
                writeAtLeast(Binding.Unit, node.value)
                text.append(node.unit, UnitPlace.Each)
            }

            is Binary -> writeBinary(node)

            is Call -> writeCall(node)

            is Convert -> writeConversion(node)
        }
    }

    private fun writeQuantity(node: Quantity) {
        // The name of such a unit already has a number: `12 bloops` is one of it.
        val place = UnitPlace.After((node.magnitude as? NumberLiteral)?.value)
        if (node.isLength) {
            text.append(node.unit, place, isAfterNumber = node.isNumberPerUnit)
        } else {
            writeMagnitude(node.magnitude)
            text.appendToNumber(node.unit, place, isAfterNumber = node.isNumberPerUnit)
        }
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
            node.right is PerUnit ||
            (node.operator == Operator.Divide && node.right.isNumberPerUnit) ||
            node.right.isNumberPerLength
        if (needsGroup) writeGroup(node.right) else writeAtLeast(tighter, node.right)
    }

    private fun writeCall(node: Call) {
        val separator = if (locale.decimalSeparator == ARGUMENT_SEPARATOR) ";" else "$ARGUMENT_SEPARATOR"
        val name = words.nameOf(node.function)
        val index = node.arguments.last().takeIf { name.isIndexed } as? NumberLiteral
        text.append(name.phrase)
        if (index != null) text.append(words.leaf(index, locale), index.span)
        text.append("(")
        asArguments(true) {
            node.arguments.filter { it !== index }.forEachIndexed { index, argument ->
                if (index > 0) text.append("$separator ")
                write(argument)
            }
        }
        text.append(")")
    }

    private fun writeConversion(node: Convert) {
        write(node.value)
        text.append(" $ARROW ")
        when (val target = node.target) {
            is Target.Unit -> text.appendTarget(target.expression)

            is Target.Units -> target.expressions.forEachIndexed { index, unit ->
                if (index > 0) text.append(Operator.Add.sign)
                text.appendTarget(unit)
            }

            is Target.Zone -> text.append(target.zone)

            is Target.NumberBase -> text.append("${words.numberBase} ${target.radix}")

            Target.Percent -> text.append(words.percent)

            is Target.Written -> text.append(words.nameOf(target.notation))

            Target.Timestamp -> text.append(words.timestamp)

            is Target.Day -> {
                target.zone?.let(text::append)
                if (target.zone != null) text.append(" $ARROW ")
                text.append(words.day)
            }
        }
    }

    private fun writeAtLeast(binding: Binding, node: Node) {
        if (node.binding >= binding) write(node) else writeGroup(node)
    }

    private fun writeGroup(node: Node) {
        text.append("(")
        asArguments(false) { write(node) }
        text.append(")")
    }

    private inline fun asArguments(areArguments: Boolean, write: () -> Unit) {
        val before = isArgument
        isArgument = areArguments
        write()
        isArgument = before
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
