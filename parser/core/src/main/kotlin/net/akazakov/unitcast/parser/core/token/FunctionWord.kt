package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.rule.Operand

/** The name of a function in a query, up to the token [end], possibly with a number that belongs to the name. */
internal class FunctionWord(val end: Int, val span: Span, private val name: FunctionName, private val index: Operand?) {
    val function = name.function
    val isSign: Boolean get() = name.isSign

    /** Whether any number of values may follow the name. */
    val takesList: Boolean get() = function.signature.arity == null

    /** The last argument if it is not among the others. */
    val lastArgument: Operand? get() = index ?: name.lastArgument?.let { Operand.number(it, span) }

    /** Whether this [number] of arguments may follow the name. */
    fun takes(number: Int): Boolean {
        val arity = function.signature.arity
        val isShort = lastArgument != null && number + 1 == arity
        val isFull =
            (arity == null || number == arity) && index == null && (name.lastArgument == null || name.isIndexed)
        return isShort || isFull
    }
}
