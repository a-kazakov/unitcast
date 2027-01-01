package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.language.languageCodes
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.Query
import net.akazakov.unitcast.parser.core.QueryParser
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.UnitCatalog
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.tree.Quantity
import net.akazakov.unitcast.parser.rules.contextRules
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.math.BigDecimal

/** Rare units whose symbols mostly mean the end of a time, a million, currencies and an angle. */
internal val clashes = setOf("R", "sb", "pm", "MN", "mN", "م.ب", "Gs", "TK", "Grad")

/** Units whose only word in this language is also one for money or for another length or area. */
private val withoutClearName = mapOf(
    "cs" to "kin",
    "de" to "square-decameter",
    "he" to "coulomb",
    "hu" to "acre",
    "ta" to "acre-cent",
    "ur" to "cup",
    "vi" to "li",
)

/** Names of CLDR that mean something else to the people who speak the language. `fw` is a femtowatt in all of them. */
private val otherMeanings = mapOf(
    // A quarter, and not a quart.
    "bs" to setOf("četvrtina", "četvrtine"),
    "ca" to setOf("quart", "quarts"),
    "gl" to setOf("cuarto", "cuartos"),
    "hr" to setOf("četvrtina", "četvrtine"),
    "it" to setOf("quarto", "quarti"),
    // A division with the same value.
    "nb" to setOf("kWh per 100 km", "kWh per 100 kilometers"),
    "sl" to setOf("četrtina", "četrtini", "četrtine", "četrtin"),
    "sq" to setOf("çerek", "çerekë"),
    // July, and not a joule.
    "es" to setOf("julio"),
    "is" to setOf("júl"),
    // A hundred, and not a century.
    "he" to setOf("מאה"),
    "mn" to setOf("зуун"),
    // One of something, and not a grain.
    "eu" to setOf("ale"),
    "fa" to setOf("دانه"),
    // The word for a piece, which is another unit here.
    "lo" to setOf("ອັນ"),
    "pl" to setOf("sztuka", "sztuki", "sztuk"),
    // A second of time, a hundredth of an acre, a hectometer, a nautical mile and an are.
    "cs" to setOf("vteřina", "vteřiny", "vteřin"),
    "bn" to setOf("শতক"),
    "my" to setOf("ဟက်တိုမီတာ"),
    "si" to setOf("නාවික සැතපුම්"),
    "km" to setOf("គ្រាប់", "អា"),
    // "Every second", and not a parsec.
    "sw" to setOf("kila sekunde"),
    // Symbols of other units, the month of December, and the end of a time.
    "az" to setOf("dek"),
    "ml" to setOf("tn"),
    "rm" to setOf("fm"),
    "zu" to setOf("CD", "ac", "dec", "c", "pm"),
)

/** What the app prints in a language can be typed again in this language. */
class PrintedNamesTest {
    /** The parser with one active language, which is also the one of the app. */
    private class Reader(code: String, region: String? = null) {
        val words = LanguageSet(listOf(code), shown = code)
        private val locale: LocaleData = with(localeOf(code)) {
            LocaleData(region ?: this.region, decimalSeparator, groupSeparator, dateOrder)
        }
        private val parser =
            QueryParser(UnitCatalog(words.spellings, UnitData.clock, UnitData.angles), words, contextRules)

        /** The units that this amount can have, the first one first, for a user with this [habit]. */
        fun unitsIn(text: String, habit: Reading? = null): List<String> {
            val uses = listOfNotNull(habit).associateWith { 1000.0 }
            val query = Query(text, locale, corpusNow, corpusZone, preferred = uses)
            val result = parser.parse(query) as? ParseResult.Success
            val quantity = result?.tree as? Quantity ?: return emptyList()
            val others = result.ambiguousWords.flatMap { it.options }.filterIsInstance<UnitReading>()
            return listOfNotNull(quantity.unit.factors.singleOrNull()?.takeIf { it.exponent == 1 }?.unit?.id) +
                others.mapNotNull { it.factors.singleOrNull()?.unit?.id }
        }
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `every name of a unit means this unit`(code: String) {
        val reader = Reader(code)
        val problems = units.flatMap { unit ->
            (places.map { reader.words.units.nameOf(unit, it) }).distinct()
                .filter { reader.unitsIn("5 $it").firstOrNull() != unit.id }
                .map { "$it is ${unit.id}: ${reader.unitsIn("5 $it").distinct()}" }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `every name of a unit in CLDR can mean this unit`(code: String) {
        val reader = Reader(code)
        // The names of English are all written by hand.
        val lines =
            javaClass.getResource("/net/akazakov/unitcast/language/$code/units.txt")?.readText()?.lines().orEmpty()
        val names = lines.filter { it.firstOrNull()?.isLetter() == true }.map { it.split("|") }.flatMap { (id, names) ->
            names.split(";").map { it.substringAfter("=") }.distinct().map { it to id }
        }
        val others = otherMeanings[code].orEmpty() + "fw"
        // A phrase such as "liters per 100 kilometers" is not a name.
        val problems = names.filter { (name) -> name !in others && name.none(Char::isDigit) }.mapNotNull { (name, id) ->
            val read = reader.unitsIn("5 $name").distinct()
            // The plain word for a horsepower or a ton can be another version of it.
            val isVersion = read.firstOrNull()?.let { UnitData.unit(it).dimension } == UnitData.unit(id).dimension
            if (id in read || isVersion) null else "$name is $id: $read"
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `every unit has a spelling that no habit gives another meaning`(code: String) {
        val reader = Reader(code)
        val spellings = reader.words.shownSpellings.groupBy({ it.reading }, { it.text })
        val problems = units.filter { it.id != withoutClearName[code] }.flatMap { unit ->
            val names = places.map { reader.words.units.nameOf(unit, it) } + spellings[UnitReading(unit)].orEmpty()
            // The same letters in another case are left out: only the case says which prefix or unit they are. The line
            // states the length of a unit without a fixed one.
            val rivals = reader.words.spellings.filter { it.text in names }.map { it.reading }.distinct()
                .filter { reading -> reading.factors.singleOrNull()?.unit?.usual != unit.usual }
            rivals.filter { habit ->
                names.distinct().none { name -> reader.unitsIn("5 $name", habit).firstOrNull() == unit.id }
            }.map { "${unit.id} next to $it: ${names.distinct()}" }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `every symbol of a unit can mean this unit`(code: String) {
        val reader = Reader(code)
        val problems = (units - withRarePrefixes).flatMap { unit ->
            // A symbol with a dot is read as the product that it is.
            places.map { reader.words.units.symbolOf(unit, it) }.distinct().filter { '·' !in it && '⋅' !in it }
                .filter { it !in clashes && unit.id !in reader.unitsIn("5 $it") }
                .map { "$it is ${unit.id}: ${reader.unitsIn("5 $it").distinct()}" }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `no symbol means another unit for the same quantity, wherever the user is`(code: String) {
        val problems = listOf("US", "GB").flatMap { region ->
            val reader = Reader(code, region)
            (units - withRarePrefixes).filter { it.id != "gigaradian" }.flatMap { unit ->
                places.map { reader.words.units.symbolOf(unit, it) }.distinct().mapNotNull { symbol ->
                    val read = reader.unitsIn("5 $symbol").firstOrNull()?.let(UnitData::unit)?.usual
                    val isOther = read != null && read != unit && read.dimension == unit.dimension
                    if (isOther) "$region: $symbol is ${unit.id}, but read as $read" else null
                }
            }
        }
        assertEquals("", problems.joinToString("\n"))
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `every name of a currency can mean this currency`(code: String) {
        val reader = Reader(code)
        val currencies = UnitData.currencies.toSet()
        val problems = reader.words.spellings
            .mapNotNull { spelling -> spelling.reading.factors.singleOrNull()?.let { spelling.text to it.unit.id } }
            .filter { (text, id) -> id in currencies && text.count(Char::isLetter) > 3 }
            // `5 marco` and `5 marc` are days in Portuguese and Catalan, because people leave out the tail of the ç.
            .filterNot { (text, _) -> text == "marc" || text.startsWith("marco", ignoreCase = true) }
            .filter { (text, id) -> id !in reader.unitsIn("5 $text") }
            .map { (text, id) -> "$text is $id: ${reader.unitsIn("5 $text").distinct()}" }
        assertEquals("", problems.joinToString("\n"))
    }

    private companion object {
        @JvmStatic
        fun languages(): List<String> = languageCodes

        /** With all their prefixes. Answers write currencies as codes. */
        val units: List<CatalogUnit> =
            UnitData.definitions.map { it.unit }.filter { it.id !in UnitData.currencies && it == it.usual }

        /** `5 pm` is a time, and nobody measures in picometers without knowing that. */
        val withRarePrefixes: Set<CatalogUnit> = UnitData.definitions.flatMap { definition ->
            definition.prefixes.filter { it.isUnlikely }.map {
                UnitData.unit(it.id + definition.unit.id)
            }
        }.toSet()

        val places: List<UnitPlace> =
            listOf("1", "2", "3", "5", "11", "21", "100", "1000000", "1.5").map { UnitPlace.After(BigDecimal(it)) } +
                UnitPlace.Each + UnitPlace.Alone
    }
}
