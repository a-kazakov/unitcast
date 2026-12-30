package net.akazakov.unitcast.parser.core.print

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
import net.akazakov.unitcast.parser.core.tree.TimeOfDay
import net.akazakov.unitcast.parser.core.tree.Timestamp

/** How tightly the parts of a printed node stick together, the loosest first. */
internal enum class Binding { Conversion, Sum, Product, Sign, Power, Unit, Atom }

internal val Node.binding: Binding
    get() = when (this) {
        is Convert -> Binding.Conversion
        is Binary -> operator.binding
        is Negate -> Binding.Sign
        is Quantity -> if (magnitude is Negate) Binding.Sign else Binding.Unit
        is Timestamp -> if (seconds is Negate) Binding.Sign else Binding.Unit
        is Percent, is PerUnit -> Binding.Unit
        is NumberLiteral, is ConstantValue, is Call, is Factorial -> Binding.Atom
        is DateValue, is TimeOfDay, is Moment -> Binding.Atom
    }

private val Operator.binding: Binding
    get() = when (this) {
        Operator.Add, Operator.Subtract -> Binding.Sum
        Operator.Multiply, Operator.Divide -> Binding.Product
        Operator.Power -> Binding.Power
    }
