package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.BaseDimension
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.RateShape
import java.math.BigDecimal

/** The lines of `units.txt`, whose header explains the format, without any calculation. */
internal class UnitFile(text: String) {
    val units: List<UnitLine>
    val aliases: List<AliasLine>
    val compounds: List<CompoundLine>

    /** Forms that come before those of all units. */
    val firstForms: List<AliasLine>

    /** The units that people use together for one amount. */
    val sets: List<SetLine>

    init {
        val (setLines, lines) = contentLines(text).partition { it.startsWith(SET) }
        val (compoundLines, others) = lines.partition { it.startsWith(COMPOUND) }
        val (firstLines, rest) = others.partition { it.startsWith(FIRST) }
        val (aliasLines, unitLines) = rest.partition { it.startsWith(ALIAS) }
        units = unitLines.map { UnitLine(it.split("|")) }
        aliases = aliasLines.map(::AliasLine)
        firstForms = firstLines.map(::AliasLine)
        compounds = compoundLines.map(::CompoundLine)
        sets = setLines.map(::SetLine)
    }

    private companion object {
        const val COMPOUND = ">"
        const val ALIAS = "+"
        const val FIRST = "*"
        const val SET = "&"
    }
}

/** A unit with its own forms. */
internal class UnitLine(fields: List<String>) {
    val id: String = fields[0]
    val one: String = fields[1]
    val many: String = fields[2]
    val symbol: String = fields[3]
    val dimension: Dimension = dimensionOf(fields[4].substringBefore(';'))
    val rate: RateShape? = fields[4].substringAfter(';', "").ifEmpty { null }?.let(::rateOf)
    val factor: String = fields[5]
    val forms: List<UnitForm> = splitList(fields[7]).map(::UnitForm)
    private val marks = fields[6].split("+").toSet()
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

/** One of the other forms of a unit. */
internal class UnitForm(mark: String) {
    private val placed = mark.trimStart('&', '!', '~', '%', '+')
    val text: String = placed.removePrefix("$").removePrefix("<").substringBefore('@')
    val caseSensitive: Boolean = mark.trimStart('&').first() in "!~%"
    val writtenBefore: Boolean = placed.first() in "$<"
    val writtenAfter: Boolean = !placed.startsWith("<")

    /** Whether it only means the unit next to a quantity of the same dimension. */
    val isPart: Boolean = mark.startsWith("&")
    val region: String? = mark.substringAfter('@', "").ifEmpty { null }
    val takesPrefixWords: Boolean = mark.startsWith("+")
    val takesPrefixSymbols: Boolean = mark.first() in "~%"

    /** Whether the symbols of the decimal prefixes can also mean the binary ones. */
    val hasBinaryReadings: Boolean = mark.startsWith("%")
}

/** More [forms] of the unit [id]. */
internal class AliasLine(line: String) {
    val id: String = line.drop(1).substringBefore('|')
    val forms: List<UnitForm> = splitList(line.substringAfter('|')).map(::UnitForm)
}

/** Units for one amount, the largest first. */
internal class SetLine(line: String) {
    private val fields = line.drop(1).split("|").map { it.trim() }
    private val units = splitList(fields[0])
    val ids: List<String> = units.map { it.substringBefore(':') }

    /** What this set writes instead of the usual symbols, by the ids of the units. */
    val symbols: Map<String, String> =
        units.filter { ':' in it }.associate { it.substringBefore(':') to it.substringAfter(':') }
    val isJoined: Boolean = fields.getOrNull(1) == "joined"
    val regions: Set<String> = splitList(fields.getOrElse(2) { "" }).toSet()
}

/** Spellings for a product of units, taken [count] times. */
internal class CompoundLine(line: String) {
    private val product = line.drop(1).substringBefore('|')
    private val written: BigDecimal? = product.substringBefore(' ').toBigDecimalOrNull()
    val count: BigDecimal = written ?: BigDecimal.ONE
    val factors: List<Pair<String, Int>> = factorsOf(if (written == null) product else product.substringAfter(' '))
    val forms: List<CompoundForm> = splitList(line.substringAfter('|')).map(::CompoundForm)
}

internal class CompoundForm(mark: String) {
    val text: String = mark.removePrefix("!").removePrefix("=")
    val caseSensitive: Boolean = mark.startsWith("!")

    /** Whether answers use this form. */
    val isShown: Boolean = mark.removePrefix("!").startsWith("=")
}

/** The ids and exponents in a product such as `foot^3/minute` or `/day`. */
internal fun factorsOf(product: String): List<Pair<String, Int>> = product.split("/").flatMapIndexed { index, part ->
    val sign = if (index == 0) 1 else -1
    val factors = part.split("*").filter { index > 0 || it.isNotEmpty() }
    factors.map { it.substringBefore('^') to sign * it.substringAfter('^', "1").toInt() }
}

internal fun contentLines(text: String): List<String> = text.lines().filter { it.isNotBlank() && !it.startsWith("#") }

internal fun splitList(text: String): List<String> = text.split(",").map { it.trim() }.filter { it.isNotEmpty() }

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
