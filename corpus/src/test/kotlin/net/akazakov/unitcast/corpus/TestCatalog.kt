package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.BaseDimension
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.RateShape
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import java.math.BigDecimal
import java.text.Normalizer
import kotlin.math.pow

/** Builds a catalog from `units.txt`, whose header explains the format, and from the currency codes of the rates. */
internal class TestCatalog(unitLines: List<String>, currencyCodes: List<String>) {
    /** A unit before its place in the order of sizes is known. */
    private class Entry(
        val id: String,
        val one: String,
        val many: String,
        val dimension: Dimension,
        val size: Double,
        val rate: RateShape?,
    )

    private val entries = LinkedHashMap<String, Entry>()

    /** Spellings by priority; the unit of each is looked up when all sizes are known. */
    private val spellings = mutableListOf<(Map<String, CatalogUnit>) -> UnitSpelling>()
    private val explicitForms = mutableSetOf<String>()

    val catalog: UnitCatalog

    init {
        val lines = unitLines.filter { it.isNotBlank() && !it.startsWith("#") }
        val (compounds, others) = lines.partition { it.startsWith(">") }
        val (aliases, units) = others.map { it.split("|") }.partition { it[1].startsWith("=") }
        val prefixed = units.flatMap(::addUnit)
        prefixed.forEach { it.add() }
        currencyCodes.filter { it !in entries }.forEach { code ->
            entries[code] = Entry(code, code, code, dimensionOf("S"), size = 1.0, rate = null)
            addSpelling(code, code)
        }
        aliases.forEach { fields ->
            val id = idOf(if (fields[1] == "=") fields[0] else fields[1].drop(1))
            fields.last().split(",").forEach { addSpelling(it, id) }
        }
        compounds.forEach(::addCompound)
        val ranked = entries.values.sortedBy { it.size }.withIndex().associate { (rank, entry) ->
            entry.id to with(entry) { CatalogUnit(id, one, many, dimension, rank, rate) }
        }
        catalog =
            UnitCatalog(
                spellings.map { it(ranked) },
                duration = ranked.getValue("second").dimension,
                angle = ranked.getValue("radian"),
            )
    }

    /** Adds a unit with its own forms and returns the prefixes that it takes. */
    private fun addUnit(fields: List<String>): List<PrefixedUnit> {
        val (id, one, many, dimensions, size) = fields
        val rate = dimensions.substringAfter(';', "").takeIf { it.isNotEmpty() }?.let(::rateOf)
        val unit = Entry(id, one, many, dimensionOf(dimensions.substringBefore(';')), size.toDouble(), rate)
        entries[id] = unit
        setOf(one, many).forEach { addSpelling(it, id) }
        val forms = fields[6].split(",").map { it.trim() }.filter { it.isNotEmpty() }
        forms.forEach { form ->
            addSpelling(
                text = form.trimStart('!', '~', '+').removePrefix("$").substringBefore('@'),
                id = id,
                caseSensitive = form.first() in "!~",
                writtenBefore = form.startsWith("$"),
                region = form.substringAfter('@', "").ifEmpty { null },
            )
        }
        val names = listOf(one, many) + forms.filter { it.startsWith("+") }.map { it.drop(1) }
        val symbols = forms.filter { it.startsWith("~") }.map { it.drop(1) }
        return prefixesOf(fields[5]).map { PrefixedUnit(unit, it, names, symbols) }
    }

    private inner class PrefixedUnit(
        private val unit: Entry,
        private val prefix: Prefix,
        private val names: List<String>,
        private val symbols: List<String>,
    ) {
        /** Adds the unit with its prefix. A form that is already taken by another unit is left out. */
        fun add() {
            val id = prefix.word + unit.id
            if (id !in entries) {
                val size = unit.size * 10.0.pow(prefix.decimals)
                entries[id] = Entry(
                    id,
                    prefix.word + unit.one,
                    prefix.word + unit.many,
                    unit.dimension,
                    size,
                    unit.rate,
                )
            }
            names.map { prefix.word + it }.filter { plain(it) !in explicitForms }.forEach { addSpelling(it, id) }
            symbols.map { prefix.symbol + it }
                .filter { plain(it) !in explicitForms }
                .forEach { addSpelling(it, id, caseSensitive = true) }
        }
    }

    /** Adds the spellings of a line such as `>1000 USD|grand`. */
    private fun addCompound(line: String) {
        val (product, forms) = line.drop(1).split("|")
        val count = product.substringBefore(' ').toBigDecimalOrNull()
        val names = if (count == null) product else product.substringAfter(' ')
        val factors = names.split("/").mapIndexed { index, factor ->
            val exponent = factor.substringAfter('^', "1").toInt()
            idOf(factor.substringBefore('^')) to if (index == 0) exponent else -exponent
        }
        forms.split(",").forEach { form ->
            spellings += { units ->
                val reading = UnitReading(
                    factors.map { (id, exponent) -> TemplateFactor(units.getValue(id), exponent) },
                    count ?: BigDecimal.ONE,
                )
                UnitSpelling(form.removePrefix("!"), reading, caseSensitive = form.startsWith("!"))
            }
        }
    }

    private fun addSpelling(
        text: String,
        id: String,
        caseSensitive: Boolean = false,
        writtenBefore: Boolean = false,
        region: String? = null,
    ) {
        explicitForms += plain(text)
        spellings += { units ->
            UnitSpelling(text, UnitReading(units.getValue(id)), caseSensitive, writtenBefore, setOfNotNull(region))
        }
    }

    private fun idOf(name: String): String =
        entries.values.first { name == it.id || name == it.one || name == it.many }.id
}

private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)

private fun dimensionOf(text: String): Dimension = text.split(" ")
    .filter { it != "1" }
    .map { it.substringBefore('^') to it.substringAfter('^', "1").toInt() }
    .fold(Dimension.None) { product, (base, exponent) ->
        product * Dimension.of(BaseDimension(base)).power(Fraction.of(exponent))
    }

private fun rateOf(text: String): RateShape {
    val (numerator, denominator) = text.removePrefix("!").split("/").map(::dimensionOf)
    return RateShape(numerator, denominator, written = text.startsWith("!"))
}

private class Prefix(
    val word: String,
    val symbol: String,
    /** The power of ten; approximate for binary prefixes. */
    val decimals: Double,
)

private val decimalPrefixes =
    listOf(
        Prefix("yotta", "Y", 24.0),
        Prefix("zetta", "Z", 21.0),
        Prefix("exa", "E", 18.0),
        Prefix("peta", "P", 15.0),
        Prefix("tera", "T", 12.0),
        Prefix("giga", "G", 9.0),
        Prefix("mega", "M", 6.0),
        Prefix("kilo", "k", 3.0),
        Prefix("hecto", "h", 2.0),
        Prefix("deca", "da", 1.0),
        Prefix("deci", "d", -1.0),
        Prefix("centi", "c", -2.0),
        Prefix("milli", "m", -3.0),
        Prefix("micro", "µ", -6.0),
        Prefix("micro", "u", -6.0),
        Prefix("nano", "n", -9.0),
        Prefix("pico", "p", -12.0),
        Prefix("femto", "f", -15.0),
        Prefix("atto", "a", -18.0),
        Prefix("zepto", "z", -21.0),
        Prefix("yocto", "y", -24.0),
    )

private val binaryPrefixes =
    listOf(
        Prefix("kibi", "Ki", 3.01),
        Prefix("mebi", "Mi", 6.02),
        Prefix("gibi", "Gi", 9.03),
        Prefix("tebi", "Ti", 12.04),
        Prefix("pebi", "Pi", 15.05),
        Prefix("exbi", "Ei", 18.06),
    )

private fun prefixesOf(kinds: String): List<Prefix> = kinds.split("+").flatMap { kind ->
    when (kind) {
        "si" -> decimalPrefixes
        "big" -> decimalPrefixes.filter { it.decimals >= 3 }
        "bin" -> binaryPrefixes
        else -> emptyList()
    }
}
