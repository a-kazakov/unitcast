package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.SetStyle
import net.akazakov.unitcast.language.UnitWords
import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.parser.core.tree.UnitFactor
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitSet
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.usual
import java.math.BigDecimal

private val superscripts = "-0123456789".toList().zip("⁻⁰¹²³⁴⁵⁶⁷⁸⁹".toList()).toMap()

/** Writes units and [places] in the [words] of one language. */
internal class UnitText(private val words: UnitWords, private val places: ZoneNames) {
    /**
     * The short name of a [unit], such as `km/h` or `lb/ft³`, which may depend on the number at its [place]. It can
     * also be one of something else: the query says what an answer measures. But it never means two units for the same
     * quantity, because a symbol says which version of a unit it is: `US gal`.
     */
    fun symbol(unit: UnitExpression, place: UnitPlace = UnitPlace.After(null)): String =
        words.shownAs(unit.usual().key()) ?: written(unit, place, words::symbolOf)

    /** The full name of a [unit], such as `kilometers/hour`. */
    fun name(unit: UnitExpression, place: UnitPlace = UnitPlace.After(null)): String =
        written(unit, place, words::nameOf)

    /** The full name of a [reading], or its length if it is not fixed, unless it only has a meaning in its query. */
    fun name(reading: Reading): String = when (reading) {
        is WordReading -> reading.id

        is ZoneReading -> places.textOf(reading.name)

        is UnitReading -> {
            val length = lengthsOf(listOf(reading.unit())).firstOrNull()
            when {
                length == null -> nameWithoutLength(reading)
                reading.factors.size == 1 -> length
                else -> "${nameWithoutLength(reading)} ($length)"
            }
        }
    }

    /**
     * Whether a [text] has the full name of the unit that is this [reading], in any form. Without a fixed length, this
     * name does not say which unit it is.
     */
    fun isNamedIn(text: String, reading: Reading): Boolean = reading is UnitReading &&
        lengthsOf(listOf(reading.unit())).isEmpty() &&
        listOf(UnitPlace.After(null), UnitPlace.After(BigDecimal.ONE), UnitPlace.Each)
            .any { name(reading.unit(), it) in text }

    /** The full name of a [reading], whatever its length is. */
    fun nameWithoutLength(reading: UnitReading): String {
        val count = if (reading.count.compareTo(BigDecimal.ONE) == 0) "" else "${reading.count.toPlainString()} "
        return count + name(reading.unit())
    }

    /** The lengths of those [units] that have no fixed one. */
    fun lengthsOf(units: List<UnitExpression>): List<String> =
        units.flatMap { it.factors }.mapNotNull { UnitData.definitionOf(it.unit).length }.map(words::lengthOf)
            .distinct()

    fun styleOf(set: UnitSet): SetStyle = words.styleOf(set)

    private fun written(unit: UnitExpression, place: UnitPlace, nameOf: (CatalogUnit, UnitPlace) -> String): String {
        fun power(factor: UnitFactor, exponent: Int, place: UnitPlace): String {
            val single = nameOf(factor.unit.single, place)
            val name = if (factor.unit.isSingle) single else "${factor.unit.count} $single"
            return name + if (exponent == 1) "" else superscript(exponent)
        }

        val (above, below) = unit.factors.partition { it.exponent > 0 }
        return if (above.isEmpty()) {
            below.joinToString("·") { power(it, it.exponent, UnitPlace.Each) }
        } else {
            above.joinToString("·") { power(it, it.exponent, if (it === above.last()) place else UnitPlace.Each) } +
                below.joinToString("") { "/" + power(it, -it.exponent, UnitPlace.Each) }
        }
    }
}

internal fun UnitReading.unit() = UnitExpression(factors.map { UnitFactor(it.unit, it.exponent, Span(0, 0)) })

internal fun superscript(exponent: Int): String = exponent.toString().map { superscripts.getValue(it) }.joinToString("")
