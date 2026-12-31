package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.unitsOnCalendar
import net.akazakov.unitcast.parser.core.AmbiguousWord
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.print.withNumbersOf
import net.akazakov.unitcast.parser.core.tree.Node
import net.akazakov.unitcast.parser.core.tree.UnitExpression

/** The names of the readings of the words in one query, which is this [tree]. Those of a year or so are its lengths. */
internal class ReadingNames(tree: Node, private val unitText: UnitText, private val locale: LocaleData) {
    /** The words for the units of durations that move a date. The calendar decides how long they are. */
    private val onCalendar: Set<Span> = tree.unitsOnCalendar().map { it.span }.toSet()

    /** The units in the query, without those that it has with several lengths. */
    private val written: Set<CatalogUnit> = tree.units().flatMap { it.factors }.map { it.unit }.distinct()
        .groupBy { it.usual }.values.mapNotNull { it.singleOrNull() }.toSet()

    /** The readings of a [word]. A length says nothing about a duration that follows the calendar. */
    fun optionsOf(word: AmbiguousWord): List<Reading> = if (word.span in onCalendar) {
        val selected = word.selected.usual()
        word.options.filter { it == word.selected || it.usual() != selected }.distinctBy { it.usual() }
    } else {
        word.options
    }

    /** The name of a [reading] in the menu of its [word]. */
    fun nameOf(reading: Reading, word: AmbiguousWord): String =
        if (word.span in onCalendar && reading is UnitReading) unitText.nameWithoutLength(reading) else nameOf(reading)

    fun nameOf(reading: Reading): String = locale.withNumbersOf(unitText.name(reading))

    /** The [answer] in these [units], with the lengths that it needs and the query does not make clear. */
    fun withLengths(answer: ShownAnswer, units: List<UnitExpression>): ShownAnswer {
        val open = units.map { unit -> UnitExpression(unit.factors.filter { it.unit !in written }) }
        return answer.of(locale.withNumbersOf(unitText.lengthsOf(open).joinToString("; ")), answer.units)
    }
}

/** The same reading with the usual length of its units. */
internal fun Reading.usual(): Reading =
    if (this is UnitReading) copy(factors = factors.map { it.copy(unit = it.unit.usual) }) else this
