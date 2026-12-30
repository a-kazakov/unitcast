package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Standing
import java.math.BigDecimal
import java.text.Normalizer

/** Turns the data files into units, their definitions and their spellings by priority. */
internal class CatalogBuilder(private val file: UnitFile, currencies: CurrencyFile) {
    private val entries = LinkedHashMap<String, Entry>()

    /** Spellings by priority. A unit exists when all sizes are known, so until then they know its id only. */
    private val drafts = mutableListOf<(Map<String, UnitDefinition>) -> UnitSpelling>()
    private val takenForms = mutableSetOf<String>()

    val definitions: Map<String, UnitDefinition>
    val spellings: List<UnitSpelling>

    init {
        file.firstForms.forEach { line -> line.forms.forEach { addForm(it, line.id, isOnlyMeaning = false) } }
        file.units.forEach(::addUnit)
        file.sets.flatMap { it.symbols.entries }.filterNot { (id, symbol) -> hasForm(id, symbol) }
            .forEach { (id, symbol) -> addSpelling(symbol, id, caseSensitive = true, Standing.Second) }
        currencies.codes.forEach(::addCurrency)
        currencies.lines.forEach { line -> line.forms.forEach { addForm(it, line.code) } }
        file.units.forEach { line -> line.prefixes.forEach { addPrefixed(line, it) } }
        file.aliases.forEach { alias -> alias.forms.forEach { addForm(it, alias.id) } }
        file.compounds.forEach(::addCompound)
        file.units.forEach(::addBinaryReadings)
        definitions = define()
        definitions.values.forEach(::addAverage)
        spellings = drafts.map { it(definitions) }
    }

    /** A line of the file, with a prefix or without. */
    private class Entry(val line: UnitLine, val prefix: Prefix?) {
        val one = prefix?.word.orEmpty() + line.one
        val many = prefix?.word.orEmpty() + line.many
        val symbol = if (line.symbol.isEmpty()) {
            UnitSymbol(one, many)
        } else {
            UnitSymbol(
                prefix?.symbol.orEmpty() + line.symbol.substringBefore('~'),
                prefix?.symbol.orEmpty() + line.symbol.substringAfter('~'),
            )
        }

        /** The calendar knows weeks and centuries, but no thousandth of them. */
        val traits = if (prefix == null) line.traits else line.traits.copy(days = null, months = null)
    }

    /** Whether the forms of the unit [id], or more forms of it, have this [text]. */
    private fun hasForm(id: String, text: String): Boolean {
        val forms = file.units.filter { it.id == id }.flatMap { it.forms }
        return (forms + file.aliases.filter { it.id == id }.flatMap { it.forms }).any { it.text == text }
    }

    private fun addUnit(line: UnitLine) {
        entries[line.id] = Entry(line, prefix = null)
        setOf(line.one, line.many).flatMap(::withSpaces).forEach { addSpelling(it, line.id) }
        line.forms.forEach { addForm(it, line.id) }
    }

    /** If this [isOnlyMeaning] of the form, no unit with a prefix gets it. */
    private fun addForm(form: UnitForm, id: String, isOnlyMeaning: Boolean = form.writtenAfter) {
        for (text in withSpaces(form.text)) {
            if (isOnlyMeaning) takenForms += plain(text)
            drafts += { units ->
                UnitSpelling(
                    text,
                    UnitReading(units.getValue(id).unit),
                    form.caseSensitive,
                    form.writtenBefore,
                    setOfNotNull(form.region),
                    form.writtenAfter,
                    isPart = form.isPart,
                )
            }
        }
    }

    /** The names with the average length. Two units of the same length share one, which means the first of them. */
    private fun addAverage(definition: UnitDefinition) {
        val average = definition.average ?: return
        listOf(average.divisor, average.target).flatMap { setOf(it.one, it.many) }.filter { it !in takenForms }
            .forEach { addSpelling(it, definition.unit.id) }
    }

    /** Adds a unit with a prefix. A form that already means something else is left out. */
    private fun addPrefixed(line: UnitLine, prefix: Prefix) {
        val id = prefix.word + line.id
        if (id !in entries) entries[id] = Entry(line, prefix)
        val names = listOf(line.one, line.many) + line.forms.filter { it.takesPrefixWords }.map { it.text }
        names.flatMap(::withSpaces).map { prefix.word + it }
            .filter { plain(it) !in takenForms }
            .forEach { addSpelling(it, id) }
        line.forms.filter { it.takesPrefixSymbols }
            .map { prefix.symbol + it.text }
            .filter { plain(it) !in takenForms }
            .forEach { addSpelling(it, id, caseSensitive = true, prefix.standing) }
    }

    /** `KB` is a kilobyte, but many people mean a kibibyte. */
    private fun addBinaryReadings(line: UnitLine) {
        line.forms.filter { it.hasBinaryReadings }.forEach { form ->
            line.prefixes.forEach { prefix ->
                prefix.decimalSymbol?.let {
                    addSpelling(it + form.text, prefix.word + line.id, caseSensitive = true, Standing.Second)
                }
            }
        }
    }

    private fun addCurrency(code: String) {
        entries[code] = Entry(UnitLine(listOf(code, code, code, code, "S", RATE, "-", "")), prefix = null)
        addSpelling(code, code)
        addForm(UnitForm("<$code"), code)
    }

    private fun addCompound(line: CompoundLine) {
        line.forms.forEach { form ->
            drafts += { units ->
                val factors = line.factors.map { (id, exponent) -> TemplateFactor(units.getValue(id).unit, exponent) }
                UnitSpelling(form.text, UnitReading(factors, line.count), form.caseSensitive)
            }
        }
    }

    private fun addSpelling(
        text: String,
        id: String,
        caseSensitive: Boolean = false,
        standing: Standing = Standing.Usual,
    ) {
        takenForms += plain(text)
        drafts += { units ->
            UnitSpelling(text, UnitReading(units.getValue(id).unit), caseSensitive, standing = standing)
        }
    }

    /** Gives every unit its size, and its place in the order of sizes. */
    private fun define(): Map<String, UnitDefinition> {
        val factors = FactorReader { id -> entries.getValue(id).line.factor }
        val scales = entries.mapValues { (_, entry) ->
            factors.scaleOf(entry.line.id, entry.prefix?.factor ?: Fraction.One)
        }
        val ranks = entries.keys
            .sortedWith { left, right -> scales.getValue(left).factor.compareTo(scales.getValue(right).factor) }
            .withIndex().associate { (rank, id) -> id to rank }

        fun unitOf(id: String, one: String, many: String): CatalogUnit {
            val line = entries.getValue(id).line
            // A unit with a prefix has a line of the unit without it.
            val part = line.part?.takeIf { line.id == id }
                ?.let { unitOf(it, entries.getValue(it).one, entries.getValue(it).many) }
            val scale = scales.getValue(id)
            return CatalogUnit(
                id,
                one,
                many,
                line.dimension,
                ranks.getValue(id),
                line.rate,
                standard = scale.currency,
                part,
                hasArbitraryZero = scale.shift.sign != 0,
            )
        }
        return entries.mapValues { (id, entry) ->
            val line = entry.line
            val scale = scales.getValue(id)
            fun named(one: String, many: String) = unitOf(id, one, many)
            // A thousandth of a century is as uncertain as the century.
            val average = line.traits.months?.let {
                val days = exactDecimal(scale.factor / scales.getValue(DAY).factor)
                val length = "${days.toPlainString()} ${entries.getValue(DAY).many}"
                Average(days, named(length, length), named("${entry.one} ($length)", "${entry.many} ($length)"))
            }
            UnitDefinition(named(entry.one, entry.many), entry.symbol, scale, entry.traits, average)
        }
    }

    private companion object {
        const val DAY = "day"
    }
}

/** Instead of a hyphen, people also write a space. */
private fun withSpaces(text: String): Set<String> = setOf(text, text.replace('-', ' '))

private fun exactDecimal(value: Fraction): BigDecimal =
    value.numerator.toBigDecimal().divide(value.denominator.toBigDecimal()).stripTrailingZeros()

/** The form in which the parser compares characters: the two micro signs, for example, are the same. */
private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
