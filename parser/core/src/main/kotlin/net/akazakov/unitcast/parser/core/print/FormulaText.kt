package net.akazakov.unitcast.parser.core.print

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.language.textOf
import net.akazakov.unitcast.parser.core.tree.NamedZone
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import kotlin.math.abs

/** The sign of a conversion. It points to the end of the line, also if this is on the left. */
internal const val ARROW = '\u2192'
private const val ARROW_LEFT = '\u2190'

/** The characters of a formula and where they come from. */
internal class FormulaText(
    private val names: UnitNames,
    private val zones: ZoneNames,
    private val decimalSeparator: Char,
) {
    private val text = StringBuilder()
    private val segments = mutableListOf<Segment>()

    fun finish(): ParsedLine {
        val isRightToLeft = text.any { Character.getDirectionality(it) in rightToLeft }
        return ParsedLine(if (isRightToLeft) text.toString().replace(ARROW, ARROW_LEFT) else text.toString(), segments)
    }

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
        if (zone == null) return
        val word = zone.word
        val name = zones.textOf(zone.name)
        append(before)
        if (word != null) append(name, word.span) else append(name)
    }

    /** The multiplied units, the last of them in this [place], and then the units that divide them after a slash. */
    fun append(unit: UnitExpression, place: UnitPlace) {
        val (above, below) = unit.factors.partition { it.exponent > 0 }
        for ((index, factor) in (above + below).withIndex()) {
            when {
                factor.exponent < 0 -> append("/")
                index > 0 -> append("\u00d7")
            }
            val isLast = factor === above.lastOrNull()
            appendPower(factor, if (isLast) place else UnitPlace.Each, abs(factor.exponent))
        }
    }

    /** The unit of an answer. It has no number that a slash could divide, so it can start with an exponent. */
    fun appendTarget(unit: UnitExpression) {
        val first = unit.factors.first()
        if (unit.factors.all { it.exponent < 0 }) {
            appendPower(first, UnitPlace.Each, first.exponent)
            if (unit.factors.size > 1) append(UnitExpression(unit.factors.drop(1)), UnitPlace.Each)
        } else {
            append(unit, UnitPlace.Alone)
        }
    }

    private companion object {
        val rightToLeft = setOf(Character.DIRECTIONALITY_RIGHT_TO_LEFT, Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC)
        val point = Regex("""(?<=\d)\.(?=\d)""")
    }

    private fun appendPower(factor: UnitFactor, place: UnitPlace, exponent: Int) {
        // A number in the name of a unit is, for example, the average length of the unit.
        append(names.textOf(factor.unit, place).replace(point, "$decimalSeparator"), factor.span)
        if (exponent != 1) append("^$exponent")
    }
}
