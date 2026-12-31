package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.language.UnitNames
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.language.textOf
import net.akazakov.unitcast.units.Length
import net.akazakov.unitcast.units.UnitSet

/** The names and the symbols of all units in one language, for the parsed line and the answers. */
public class UnitWords internal constructor(private val lines: UnitLines, private val rules: PluralRules) :
    UnitNames {
    private val byId: Map<String, UnitNameLine> = lines.names.associateBy { it.id }
    private val compounds: Map<String, String> = lines.compounds.mapNotNull { line ->
        line.shown?.let { line.key to it }
    }.toMap()

    override fun nameOf(unit: CatalogUnit, place: UnitPlace): String {
        val (prefix, base) = partsOf(unit.usual.id)
        // A currency has no name but its code.
        val name = byId[base]?.name?.at(place, rules) ?: base
        return prefix?.word?.before(name) ?: name
    }

    /** The names of the [unit] in all forms. */
    internal fun namesOf(unit: CatalogUnit): Set<String> {
        val (prefix, base) = partsOf(unit.usual.id)
        return byId.getValue(base).name.all.map { prefix?.word?.before(it) ?: it }.toSet()
    }

    /** The short name, such as `km`, or the full one if the unit has no other. */
    public fun symbolOf(unit: CatalogUnit, place: UnitPlace): String {
        val (prefix, base) = partsOf(unit.usual.id)
        val line = byId[base]
        val symbol = line?.symbol?.at(place, rules)
        val before = if (line?.hasLatinSymbol == true) prefix?.latinSymbols else prefix?.symbols
        // Nobody could read a symbol of a prefix in front of an abbreviation such as "yrs".
        val isReadable = prefix == null || line?.forms.orEmpty().any { it.takesPrefixSymbols && it.text == symbol }
        return if (symbol == null || !isReadable) nameOf(unit, place) else before?.first().orEmpty() + symbol
    }

    /** What a unit without a fixed length is long, and what this length is, such as `365.25 days, Julian year`. */
    public fun lengthOf(length: Length): String =
        listOfNotNull(textOf(checkNotNull(length.alone.statedLength)), length.note?.let(lines.notes::getValue))
            .joinToString(", ")

    /** The short name of a compound unit with this [key], such as `mph`, or `null`. */
    public fun shownAs(key: String): String? = compounds[key]

    /** How the [set] writes its units. */
    public fun styleOf(set: UnitSet): SetStyle {
        val line = lines.sets.find { it.ids == set.units.map { unit -> unit.id } }
        return SetStyle(line?.symbols.orEmpty(), line?.isJoined == true)
    }

    /** The unit [id] if it has a line, or its prefix and the unit after it. */
    private fun partsOf(id: String): Pair<PrefixLine?, String> {
        val prefix = if (id in byId) {
            null
        } else {
            lines.prefixes.find { id.startsWith(it.id) && id.removePrefix(it.id) in byId }
        }
        return prefix to id.removePrefix(prefix?.id.orEmpty())
    }
}

/** How several units of one amount are written, as in `1h 30m`. */
public class SetStyle(
    /** Instead of the usual symbols, by the ids of the units. */
    public val symbols: Map<String, String>,
    /** Whether there are no spaces between the numbers and the symbols. */
    public val isJoined: Boolean,
)

/** Languages that write a [name] with a capital do not do so in the middle of the word. */
internal fun String.before(name: String): String =
    if (first().isUpperCase()) this + name.replaceFirstChar { it.lowercase() } else this + name
