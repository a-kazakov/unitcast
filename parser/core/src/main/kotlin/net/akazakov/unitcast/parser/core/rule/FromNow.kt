package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.tree.Binary
import net.akazakov.unitcast.parser.core.tree.Operator

/** A [duration] that a word behind it adds to now or to today, or takes from it. */
public class FromNow(public val duration: Operand, public val operator: Operator)

/** This moment as a duration from now, if it is written so: the word for now stands behind the duration. */
public fun Operand.fromNow(moments: MomentAlgebra): FromNow? = (node as? Binary)
    ?.takeIf { type.isMoment && it.left.span.start > it.right.span.start }
    ?.let { FromNow(Operand(it.right, ValueType.quantity(moments.duration)), it.operator) }
