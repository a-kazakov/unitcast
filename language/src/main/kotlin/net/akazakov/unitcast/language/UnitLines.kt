package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Singular
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Standing
import net.akazakov.unitcast.units.factorsOf
import java.math.BigDecimal

/** How one language writes units. The header of `common/units.txt` explains the format of the lines. */
internal class UnitLines(lines: List<String>, private val fallback: Fallback? = null) {
    /** For units without a name or a symbol of their own: the names in [english], and the international symbols. */
    class Fallback(
        val english: UnitLines,
        val latin: UnitLines,
        /** Whether the language writes units in Latin letters, so that these symbols are also its own. */
        val usesLatin: Boolean,
    )

    private val byMark: Map<Char?, List<String>> =
        lines.groupBy({ line -> line.first().takeIf { it in MARKS } }, { it.trimStart(*MARKS.toCharArray()) })

    private val ownNames = linesWith(null).map { UnitNameLine(it.split("|")) }.asReversed().associateBy { it.id }
    val names: List<UnitNameLine> = if (fallback == null) {
        ownNames.values.reversed()
    } else {
        fallback.english.names.map { withFallback(ownNames[it.id], it, fallback) } +
            (ownNames - fallback.english.ownNames.keys).values
    }
    val aliases: List<AliasLine> = linesWith('+').map(::AliasLine)

    /** Forms that go before those of all units. */
    val firstForms: List<AliasLine> = linesWith('*').map(::AliasLine)
    val compounds: List<CompoundLine> = linesWith('>').map(::CompoundLine) +
        fallback?.takeIf { it.usesLatin }?.latin?.compounds.orEmpty()
    val sets: List<SetLine> = linesWith('&').map(::SetLine)
    val prefixes: List<PrefixLine> = linesWith('^').map { line ->
        PrefixLine(line, fallback?.latin?.prefixes?.find { it.id == line.substringBefore('|') })
    }
    val currencies: List<CurrencyLine> = linesWith('=').map(::CurrencyLine)

    /** What the lengths of units are that are more than a number of days. */
    val notes: Map<String, String> = linesWith('%').associate { it.substringBefore('|') to it.substringAfter('|') }

    private val singulars: Map<String, Singular> = linesWith('?').flatMap { line ->
        val kind = if (line.startsWith("|in|")) Singular.Whole else Singular.Asked
        splitList(line.substringAfterLast('|')).map { it to kind }
    }.toMap()

    /** What a question means by the [text], one word of which may be an adjective, such as "cubic". */
    fun singularOf(text: String): Singular? {
        val words = text.lowercase().split(' ')
        return singulars[words.first()] ?: words.last().takeIf { words.size == 2 }?.let { singulars[it] }
    }

    private fun withFallback(own: UnitNameLine?, english: UnitNameLine, fallback: Fallback): UnitNameLine {
        val latin = fallback.latin.ownNames[english.id]
        val isNeeded = latin != null && (own?.symbol == null || fallback.usesLatin)
        val name = own?.name ?: english.name
        val forms = own?.forms.orEmpty() + if (isNeeded) latin.forms.map { it.copy(isLatin = true) } else emptyList()
        // People also write the international symbol of a unit in `names.txt`.
        val hasLatinSymbol = own?.symbol == null || own.symbol.all == latin?.symbol?.all
        return UnitNameLine(english.id, name, own?.symbol ?: latin?.symbol, forms, hasLatinSymbol)
    }

    private fun linesWith(mark: Char?): List<String> = byMark[mark].orEmpty()

    private companion object {
        const val MARKS = "+*>&^=?%"
    }
}

/** A unit with its name, its symbol and its other forms. */
internal class UnitNameLine(
    val id: String,
    val name: NameForms,
    /** `null` if answers write the full name. */
    val symbol: NameForms?,
    val forms: List<UnitForm>,
    /** Whether the symbol takes the international symbols of the prefixes. */
    val hasLatinSymbol: Boolean = true,
) {
    constructor(fields: List<String>) : this(
        fields[0],
        NameForms(fields[1]),
        fields[2].ifEmpty { null }?.let(::NameForms),
        splitList(fields[3]).map(::UnitForm),
        hasLatinSymbol = false,
    )
}

/** One of the other forms of a unit. */
internal data class UnitForm(
    private val mark: String,
    /** Whether the form takes the international symbols of the prefixes. */
    val isLatin: Boolean = false,
) {
    private val placed = mark.trimStart('&', '!', '~', '%', '+')
    val text: String = placed.removePrefix("$").removePrefix("<").substringBefore('@')
    val caseSensitive: Boolean = mark.trimStart('&').first() in "!~%"
    val standing: Standing = if (mark.startsWith("!!")) Standing.Rare else Standing.Usual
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
    val id: String = line.substringBefore('|')
    val forms: List<UnitForm> = splitList(line.substringAfter('|')).map(::UnitForm)
}

/** How a set of units for one amount is written, if not with the usual symbols and spaces. */
internal class SetLine(line: String) {
    private val units = splitList(line.substringBefore('|'))
    val ids: List<String> = units.map { it.substringBefore(':') }
    val symbols: Map<String, String> =
        units.filter { ':' in it }.associate { it.substringBefore(':') to it.substringAfter(':') }
    val isJoined: Boolean = line.substringAfter('|', "") == "joined"
}

/** Spellings for a product of units, taken [count] times. */
internal class CompoundLine(line: String) {
    private val product = line.substringBefore('|')
    private val written: BigDecimal? = product.substringBefore(' ').toBigDecimalOrNull()

    /** What the units multiply, such as `mile/hour`. */
    val key: String = if (written == null) product else product.substringAfter(' ')
    val count: BigDecimal = written ?: BigDecimal.ONE
    val factors: List<Pair<String, Int>> = factorsOf(key)
    private val marks: List<String> = splitList(line.substringAfter('|'))
    val forms: List<UnitForm> = marks.map(::formOf)

    /** The form that answers use. */
    val shown: String? = marks.find { SHOWN in it }?.let { formOf(it).text }

    private fun formOf(mark: String) = UnitForm(mark.replace(SHOWN, ""))

    private companion object {
        const val SHOWN = "="
    }
}

/** The words and the symbols of the prefix [id]. Answers use the first of them. */
internal class PrefixLine(line: String, latin: PrefixLine? = null) {
    private val fields = line.split("|")
    val id: String = fields[0]
    val words: List<String> = splitList(fields[1])
    val word: String get() = words.first()

    /** International symbols, for units with such a symbol. */
    val latinSymbols: List<String> = latin?.symbols ?: splitList(fields[2])
    val symbols: List<String> = splitList(fields[2]).ifEmpty { latinSymbols }

    /** For a binary prefix, the symbol that people borrow from the decimal one, in upper case. */
    val borrowed: String? = latin?.borrowed ?: fields.getOrNull(3)
}

/** A currency and everything that means it, except its code. */
internal class CurrencyLine(line: String) {
    private val fields = line.split("|")
    val code: String = fields[0]

    /** Signs and abbreviations, then the names alone, then the names with a country. */
    val forms: List<UnitForm>

    init {
        val names = splitList(fields.getOrElse(2) { "" })
        val fullNames = splitList(fields.getOrElse(3) { "" }).flatMap { country -> names.map { "$country $it" } }
        forms = splitList(fields[1]).map { UnitForm(onBothSides(it)) } + (names + fullNames).map(::UnitForm)
    }

    private fun onBothSides(mark: String): String =
        if ('<' in mark) mark else mark.takeWhile { it == '!' } + "$" + mark.trimStart('!')
}
