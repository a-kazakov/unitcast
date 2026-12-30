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
        val (setLines, unitLines) = contentLines(text).partition { it.startsWith(SET) }
        units = unitLines.map { UnitLine(it.split("|")) }
        sets = setLines.map { SetLine(it.drop(1)) }
    }

    private companion object {
        const val SET = "&"
    }
}

/** What holds for a unit in every language. */
internal class UnitLine(fields: List<String>) {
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

    /** Whether pi refers to this unit. */
    val isCircular: Boolean = "pi" in marks

    /** The id of the unit that a number directly after this one has, or `null`. */
    val part: String? = textAfter("part:")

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
