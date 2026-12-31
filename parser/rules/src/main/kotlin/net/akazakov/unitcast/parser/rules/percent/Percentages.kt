package net.akazakov.unitcast.parser.rules.percent

import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.ValueType
import net.akazakov.unitcast.parser.core.tree.Percent
import net.akazakov.unitcast.parser.core.tree.isBelowOne

/** The percentage that a discount takes away, if this is the one that it leaves, or `null`. */
internal fun Operand.discount(): Operand? = (node as? Percent)?.discount?.let { Operand(it, ValueType.Percent) }

internal fun Operand.isPart(): Boolean = type.kind == ValueType.Kind.Number && node.isBelowOne()

internal fun Operand.isPercent(): Boolean = type.kind == ValueType.Kind.Percent
