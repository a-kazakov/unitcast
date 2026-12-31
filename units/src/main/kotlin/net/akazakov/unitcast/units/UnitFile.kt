package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.BaseDimension
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.RateShape

/** The lines of `units.txt`, whose header explains the format, without any calculation. */
internal class UnitFile(text: String) {
    val units: List<UnitLine>

    /** The units that people use together for one amount. */
    val sets: List<SetLine>

    init {
        val lines = contentLines(text)
            .groupBy({ line -> line.first().takeIf { it in MARKS } }, { it.trimStart(*MARKS) })
        val lengths = lines[LENGTHS].orEmpty().associate { line ->
            line.substringBefore('|') to line.substringAfter('|').split(",").map(::LengthMark)
        }
        units = lines[null].orEmpty().map { UnitLine(it.split("|")) }.flatMap { it.withLengths(lengths) }
        sets = lines[SET].orEmpty().map(::SetLine)
    }

    private companion object {
        const val SET = '&'
        const val LENGTHS = '%'
        val MARKS = charArrayOf(SET, LENGTHS)
    }
}

/** One of the lengths of a unit in days, such as `366` or `365.25=julian`. */
internal class LengthMark(text: String) {
    val days: String = text.substringBefore('=')
    val note: String? = text.substringAfter('=', "").ifEmpty { null }

    /** What the id of a unit with this length ends with. */
    val ending: String = "-" + (note ?: days)
}

/** What is true for a unit in every language. */
internal class UnitLine(
    private val fields: List<String>,
    /** The id of the unit that this one is with another length. */
    val usualId: String = fields[0],
    /** What its length is, if this has a name. */
    val note: String? = null,
    /** The unit whose length decides about this one, or `null`. */
    val lengthOf: String? = null,
) {
    val id: String = fields[0]
    val dimension: Dimension = dimensionOf(fields[1].substringBefore(';'))
    val rate: RateShape? = fields[1].substringAfter(';', "").ifEmpty { null }?.let(::rateOf)
    val factor: String = fields[2]
    private val marks = fields[3].split("+").toSet()
    val prefixes: List<Prefix> = prefixesFor(marks)
    val traits: Traits = Traits(
        turningOf(marks),
        days = numberAfter("days:"),
        months = numberAfter("months:"),
        isLogarithmic = "log" in marks,
    )

    /** Whether an angle without a written unit can be in this one. */
    val isOpenAngle: Boolean = "open" in marks

    /** Whether pi counts this unit. */
    val isCircular: Boolean = "pi" in marks

    /** The id of the unit that a number directly after this one has, or `null`. */
    val part: String? = textAfter("part:")

    /** This unit and those that it is with each other one of the [lengths] of units, which are here by their ids. */
    fun withLengths(lengths: Map<String, List<LengthMark>>): List<UnitLine> {
        val decisive = (listOf(id) + factor.split('*', '/', '+')).find { it in lengths } ?: return listOf(this)
        return listOf(UnitLine(fields, lengthOf = decisive)) + lengths.getValue(decisive).map { mark ->
            val size = if (decisive == id) "${mark.days}*day" else factor.replace(decisive, decisive + mark.ending)
            UnitLine(listOf(id + mark.ending, fields[1], size, fields[3]), id, mark.note, decisive + mark.ending)
        }
    }

    private fun numberAfter(mark: String): Int? = textAfter(mark)?.toInt()

    private fun textAfter(mark: String): String? = marks.firstOrNull { it.startsWith(mark) }?.removePrefix(mark)
}

/** Units for one amount, the largest first. */
internal class SetLine(line: String) {
    val ids: List<String> = line.substringBefore('|').split(",")
    val regions: Set<String> = line.substringAfter('|', "").split(",").filter { it.isNotEmpty() }.toSet()
}

/** The ids and exponents in a product such as `foot^3/minute` or `/day`. */
public fun factorsOf(product: String): List<Pair<String, Int>> = product.split("/").flatMapIndexed { index, part ->
    val sign = if (index == 0) 1 else -1
    val factors = part.split("*").filter { index > 0 || it.isNotEmpty() }
    factors.map { it.substringBefore('^') to sign * it.substringAfter('^', "1").toInt() }
}

internal fun contentLines(text: String): List<String> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }

private fun turningOf(marks: Set<String>): Turning? = when {
    "angle" in marks -> Turning.Angle
    "cycle" in marks -> Turning.Cycle
    else -> null
}

internal fun dimensionOf(text: String): Dimension = text.split(" ")
    .filter { it != "1" }
    .fold(Dimension.None) { product, power ->
        val base = Dimension.of(BaseDimension(power.substringBefore('^')))
        product * base.power(Fraction.of(power.substringAfter('^', "1").toInt()))
    }

private fun rateOf(text: String): RateShape {
    val (numerator, denominator) = text.removePrefix("!").split("/").map(::dimensionOf)
    return RateShape(numerator, denominator, written = text.startsWith("!"))
}
