package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.language.textOf
import net.akazakov.unitcast.units.Length
import net.akazakov.unitcast.units.Prefix
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitLengths
import java.text.Normalizer

/** Collects all spellings of the units in one language, those with the highest priority first. */
internal class SpellingBuilder(
    /** The code of the language. */
    private val language: String,
    private val lines: UnitLines,
    private val words: UnitWords,
    /** What the language calls everything else, in lower case. */
    private val otherWords: Set<String>,
) {
    /** The first line of a prefix counts, as for the units. */
    private val prefixes = lines.prefixes.asReversed().associateBy { it.id }
    private val taken = HashSet<String>()

    private val collected: MutableList<UnitSpelling> = mutableListOf()

    /** Those of the names that state a length go last, and mean only this length. */
    val spellings: List<UnitSpelling>

    init {
        lines.firstForms.forEach { line -> line.forms.forEach { addForm(it, readingOf(line), isOnlyMeaning = false) } }
        lines.names.forEach(::addUnit)
        lines.sets.flatMap { it.symbols.entries }.filterNot { (id, symbol) -> hasForm(id, symbol) }
            .forEach { (id, symbol) -> add(symbol, id, caseSensitive = true, isUnlikely = true) }
        UnitData.currencies.forEach(::addCurrency)
        lines.currencies.forEach { line -> line.forms.forEach { addForm(it, readingOf(line.code)) } }
        lines.names.forEach { line -> UnitData.definitionOf(line.id).prefixes.forEach { addPrefixed(line, it) } }
        lines.aliases.forEach { alias -> alias.forms.forEach { addForm(it, readingOf(alias.id)) } }
        lines.compounds.forEach(::addCompound)
        // What an answer writes can be typed, unless it already means something else.
        val known = collected.mapTo(HashSet()) { it.text }
        lines.names.forEach { line ->
            line.symbol?.all.orEmpty().filterNot { it in known }
                .forEach { add(it, line.id, caseSensitive = true) }
        }
        addReplacedNames()
        lines.names.forEach(::addBinaryReadings)
        val open = collected.flatMap(::withAllLengths)
        collected.clear()
        UnitData.definitions.forEach { definition -> definition.length?.let(::addLength) }
        spellings = open + collected
    }

    /** Whether the forms of the unit [id], or more forms of it, have this [text]. */
    private fun hasForm(id: String, text: String): Boolean {
        val forms = lines.names.filter { it.id == id }.flatMap { it.forms }
        return (forms + lines.aliases.filter { it.id == id }.flatMap { it.forms }).any { it.text == text }
    }

    private fun addUnit(line: UnitNameLine) {
        line.name.all.forEach { name -> withSpaces(name).forEach { add(it, line.id, isName = it == name) } }
        line.forms.forEach { addForm(it, readingOf(line.id)) }
    }

    /** If this [isOnlyMeaning] of the form, no unit with a prefix gets it. */
    private fun addForm(form: UnitForm, reading: UnitReading, isOnlyMeaning: Boolean = form.writtenAfter) {
        for (text in withSpaces(form.text)) {
            if (isOnlyMeaning) taken += plain(text)
            collected += UnitSpelling(
                text,
                reading,
                form.caseSensitive,
                form.writtenBefore,
                setOfNotNull(form.region),
                form.writtenAfter,
                form.isUnlikely,
                form.isPart,
                language = language,
                singular = lines.singularOf(text),
            )
        }
    }

    private fun addCurrency(code: String) {
        add(code, code, isName = true)
        addForm(UnitForm("<$code"), readingOf(code))
    }

    /** Adds a unit with a prefix. A form that already means something else is left out. */
    private fun addPrefixed(line: UnitNameLine, prefix: Prefix) {
        val id = prefix.id + line.id
        val written = prefixes.getValue(prefix.id)
        for (name in line.name.all) {
            withSpaces(name).forEach { addUnlessTaken(written.word.before(it), id, isName = it == name) }
        }
        val aliases = lines.aliases.filter { it.id == line.id }.flatMap { it.forms }
        val forms = (line.forms + aliases).filter { it.takesPrefixWords }.flatMap { withSpaces(it.text) }
        for (word in written.words) {
            val names = if (word == written.word) emptySet() else line.name.all
            (names + forms).forEach { addUnlessTaken(word.before(it), id) }
        }
        for (form in line.forms.filter { it.takesPrefixSymbols }) {
            for (symbol in if (form.isLatin) written.latinSymbols else written.symbols) {
                addUnlessTaken(symbol + form.text, id, caseSensitive = true, prefix.isUnlikely)
            }
        }
    }

    /** The name in CLDR can be typed even if answers have a better one, unless it already means something else. */
    private fun addReplacedNames() {
        val known = collected.mapTo(HashSet(otherWords)) { it.text.lowercase() }
        for (line in lines.replacedNames) {
            // A name with a number is a formula, which has its own meaning.
            line.name.all.flatMap(::withSpaces).filter { it.lowercase() !in known && it.none(Char::isDigit) }
                .forEach { add(it, line.id) }
        }
    }

    /** `KB` is a kilobyte, but many people mean a kibibyte. */
    private fun addBinaryReadings(line: UnitNameLine) {
        for (form in line.forms.filter { it.hasBinaryReadings }) {
            for (prefix in UnitData.definitionOf(line.id).prefixes) {
                prefixes.getValue(prefix.id).borrowed?.let {
                    add(it + form.text, prefix.id + line.id, caseSensitive = true, isUnlikely = true)
                }
            }
        }
    }

    private fun addCompound(line: CompoundLine) {
        val reading = readingOf(line)
        line.forms.mapTo(collected) { form ->
            UnitSpelling(
                form.text,
                reading,
                form.caseSensitive,
                form.writtenBefore,
                writtenAfter = form.writtenAfter,
                language = language,
                singular = lines.singularOf(form.text),
            )
        }
    }

    /** The names with a length. Two units of the same length share one, which means the first of them. */
    private fun addLength(length: Length) {
        val unit = length.alone
        val text = words.textOf(unit, UnitPlace.Alone)
        val names = listOf(text) + words.namesOf(unit).map { "$it ($text)" }
        names.forEach { addUnlessTaken(it, unit.id, isName = true) }
    }

    private fun addUnlessTaken(
        text: String,
        id: String,
        caseSensitive: Boolean = false,
        isUnlikely: Boolean = false,
        isName: Boolean = false,
    ) {
        if (plain(text) !in taken) add(text, id, caseSensitive, isUnlikely, isName)
    }

    private fun add(
        text: String,
        id: String,
        caseSensitive: Boolean = false,
        isUnlikely: Boolean = false,
        isName: Boolean = false,
    ) {
        taken += plain(text)
        collected += UnitSpelling(
            text,
            readingOf(id),
            caseSensitive,
            isUnlikely = isUnlikely,
            isName = isName,
            language = language,
            singular = lines.singularOf(text),
        )
    }
}

private fun readingOf(id: String) = UnitReading(UnitData.unit(id))

private fun readingOf(line: CompoundLine) =
    UnitReading(line.factors.map { (id, exponent) -> TemplateFactor(UnitData.unit(id), exponent) }, line.count)

/** The spelling with each length that its unit can have. None of them is the one name of its unit. */
private fun withAllLengths(spelling: UnitSpelling): List<UnitSpelling> {
    val factors = spelling.reading.factors
    val open = factors.find { UnitData.definitionOf(it.unit).length != null } ?: return listOf(spelling)
    return UnitLengths.allOf(open.unit).map { unit ->
        val exchanged = factors.map { if (it === open) it.copy(unit = unit) else it }
        spelling.meaning(UnitReading(exchanged, spelling.reading.count))
    }
}

/** Instead of a hyphen, people also write a space. */
private fun withSpaces(text: String): Set<String> = setOf(text, text.replace('-', ' '))

/** The form in which the parser compares characters: the two micro signs, for example, are the same. */
private fun plain(text: String): String = Normalizer.normalize(text, Normalizer.Form.NFKC)
