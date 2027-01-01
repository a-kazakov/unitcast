package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.BaseDimension
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.StatedLength
import java.math.BigInteger

/** Turns the lines of the data files into units with their sizes. */
internal class DefinitionBuilder(units: List<UnitLine>, currencies: List<String>) {
    private val entries = LinkedHashMap<String, Entry>()
    private val factors = FactorReader { id -> entries.getValue(id).line.factor }

    val definitions: Map<String, UnitDefinition>

    init {
        units.forEach { entries[it.id] = Entry(it, prefix = null) }
        currencies.forEach { entries[it] = Entry(UnitLine(listOf(it, "S", RATE, "-")), prefix = null) }
        for (line in units) {
            line.prefixes.forEach { entries[it.id + line.id] = Entry(line, it) }
        }
        definitions = define()
    }

    /** A line of the file, with a prefix or without. */
    private class Entry(val line: UnitLine, val prefix: Prefix?) {
        /** The calendar knows weeks and centuries, but no thousandth of them. */
        val traits = if (prefix == null) line.traits else line.traits.copy(days = null, months = null)

        /** The id of the unit this is a different-length variant of. */
        val usualId = prefix?.id.orEmpty() + line.usualId
    }

    /** Gives every unit its size, and its place in the order of sizes. */
    private fun define(): Map<String, UnitDefinition> {
        val scales = entries.mapValues { (_, entry) ->
            factors.scaleOf(entry.line.id, entry.prefix?.factor ?: Fraction.One)
        }
        val ranks = entries.keys
            .sortedWith { left, right -> scales.getValue(left).factor.compareTo(scales.getValue(right).factor) }
            .withIndex().associate { (rank, id) -> id to rank }

        fun unitOf(id: String): CatalogUnit {
            val entry = entries.getValue(id)
            if (id != entry.usualId) return unitOf(entry.usualId).variant(id)
            val line = entry.line
            val scale = scales.getValue(id)
            return CatalogUnit(
                id,
                line.dimension,
                ranks.getValue(id),
                line.rate,
                standard = scale.currency,
                // A prefixed unit has a line for the unit without the prefix.
                part = line.part?.takeIf { line.id == id }?.let(::unitOf),
                hasArbitraryZero = scale.shift.sign != 0,
                // Each thing that people count has a dimension of its own, with its name.
                isCounted = line.dimension == Dimension.of(BaseDimension(id)),
            )
        }
        val day = unitOf(DAY)
        return entries.mapValues { (id, entry) ->
            val unit = unitOf(id)
            val scale = scales.getValue(id)
            // A thousandth of a century is as uncertain as the century.
            val length = entry.line.lengthOf?.let { decidedBy ->
                lengthOf(unit, scale.factor / scales.getValue(DAY).factor, day, entry.line.divisor, decidedBy)
            }
            UnitDefinition(
                unit,
                scale,
                entry.traits,
                entry.line.prefixes.takeIf { entry.prefix == null }.orEmpty(),
                length,
            )
        }
    }

    private companion object {
        const val DAY = "day"
    }
}

private fun lengthOf(unit: CatalogUnit, days: Fraction, day: CatalogUnit, divisor: BigInteger, decidedBy: String) =
    Length(
        days,
        unit.stating(StatedLength(days, day, isWholeName = true, divisor)),
        unit.stating(StatedLength(days, day, isWholeName = false, divisor)),
        decidedBy,
    )
