package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import kotlin.math.abs

/** The characters of a formula and where they come from. */
internal class FormulaText(private val decimalSeparator: Char) {
    private val text = StringBuilder()
    private val segments = mutableListOf<Segment>()

    fun finish(): ParsedLine = ParsedLine(text.toString(), segments)

    fun append(printed: String) {
        text.append(printed)
    }

    /** Appends a piece that the part [source] of the query says. */
    fun append(printed: String, source: Span) {
        segments += Segment(Span(text.length, text.length + printed.length), source)
        text.append(printed)
    }

    /** The name of a [zone]. If it could mean another place, it is a segment, so that the interface can find it. */
    fun append(zone: NamedZone?, before: String = "") {
        val word = zone?.word
        if (zone != null) append(before)
        if (word != null) append(zone.name, word.span) else append(zone?.name.orEmpty())
    }

    /** The multiplied units and then the units that divide them, each after a slash. */
    fun append(unit: UnitExpression, isPlural: Boolean) {
        val (above, below) = unit.factors.partition { it.exponent > 0 }
        for ((index, factor) in (above + below).withIndex()) {
            when {
                factor.exponent < 0 -> append("/")
                index > 0 -> append("\u00d7")
            }
            val isLast = factor === above.lastOrNull()
            appendPower(factor, isPlural && isLast, abs(factor.exponent))
        }
    }

    /** The unit of an answer. It has no number that a slash could divide, so it can start with an exponent. */
    fun appendTarget(unit: UnitExpression) {
        val first = unit.factors.first()
        if (unit.factors.all { it.exponent < 0 }) {
            appendPower(first, isPlural = false, first.exponent)
            if (unit.factors.size > 1) append(UnitExpression(unit.factors.drop(1)), isPlural = false)
        } else {
            append(unit, isPlural = true)
        }
    }

    private fun appendPower(factor: UnitFactor, isPlural: Boolean, exponent: Int) {
        // The only point in the name of a unit is that of a number, such as the average length of the unit.
        val name = if (isPlural) factor.unit.many else factor.unit.one
        append(name.replace('.', decimalSeparator), factor.span)
        if (exponent != 1) append("^$exponent")
    }
}
