package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.language.OperatorWord
import net.akazakov.unitcast.parser.core.language.PowerWord
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal

/** The lines of `words.txt` with words between two values. */
internal val relationKeys: Set<String> =
    setOf("per", "for", "over", "in", "to", "into", "of", "on", "off", "by", "at")

private val common = LanguageFiles("common")

/** The language whose names of units and places stand in for those that another one does not have. */
internal const val ENGLISH = "en"

private val englishUnits by lazy { UnitLines(LanguageFiles(ENGLISH).lines("names.txt")) }
private val latinUnits by lazy { UnitLines(common.lines("latin.txt")) }

/** Everything that the data files say about the language with this [code]. */
internal class Language(val code: String) {
    private val files = LanguageFiles(code)
    val words: WordLines = WordLines(files.lines("calendar.txt") + files.lines("words.txt") + common.lines("words.txt"))
    val unitLines: UnitLines = UnitLines(
        common.lines("units.txt") + files.lines("names.txt") + files.lines("units.txt"),
        if (code == ENGLISH) null else UnitLines.Fallback(englishUnits, latinUnits, "latin" in words.keys),
    )
    val places: LocalPlaces = LocalPlaces(files, words)
    val plurals: PluralRules = PluralRules(words.all("plural").associate { checkNotNull(it.argument) to it.text })
    val unitWords: UnitWords = UnitWords(unitLines, plurals)

    val roles: List<RoleWord> = (words.keys - otherKeys).flatMap { key ->
        words.map(key) { phrase, entry ->
            val exact = phrase.removePrefix(EXACT)
            RoleWord(exact, WordRole(key), entry.number, caseSensitive = exact != phrase || key in caseSensitiveRoles)
        }
    }

    /** The roles between two values that each phrase has. */
    val relations: Map<String, Set<String>> by lazy {
        val words = roles.filter { it.role.id in relationKeys }
        words.groupBy({ it.phrase }, { it.role.id }).mapValues { it.value.toSet() }
    }
    val ruleWords: Set<String> by lazy { roles.mapTo(HashSet()) { it.phrase } }
    val spellings: List<UnitSpelling> by lazy { SpellingBuilder(unitLines, unitWords).spellings }

    /** What stands for a unit, in lower case. */
    val unitTexts: Set<String> by lazy { spellings.mapTo(HashSet()) { it.text.lowercase() } }

    /** Whether [text], perhaps without its accents, stands for a unit. */
    fun hasUnit(text: String): Boolean = keyOf(text) in unitTexts

    /** The words for units without the names of currencies. */
    val unitForms: Set<String> by lazy { unitLines.names.flatMap { it.forms }.mapTo(HashSet()) { it.text } }
    val operators: List<OperatorWord> =
        operatorKeys.flatMap { (key, operator) -> words.map(key) { phrase, _ -> OperatorWord(phrase, operator) } }
    val functions: List<FunctionName> = functionsOf("function", isAfter = false) +
        functionsOf("function-after", isAfter = true)
    val powerSuffixes: List<PowerWord> = powersOf("exponent-after")
    val powerPrefixes: List<PowerWord> = powersOf("exponent-before")
    val numberWords: List<NumberWord> = words.map("number") { phrase, entry ->
        val value = BigDecimal(checkNotNull(entry.argument))
        NumberWord(phrase, value, kindOf(value))
    } + words.map("myriad") { phrase, entry ->
        NumberWord(phrase, BigDecimal(checkNotNull(entry.argument)), NumberWordKind.Myriad)
    } + words.map("dozen") { phrase, _ -> NumberWord(phrase, dozen, NumberWordKind.Dozen) } +
        words.map("part") { phrase, entry ->
            NumberWord(phrase, BigDecimal(checkNotNull(entry.argument)), NumberWordKind.Fraction)
        }

    /** The argument is a power of ten. Only the first letter of all is clear without a unit. */
    val numberSuffixes: List<NumberSuffix> = words.map("letters") { phrase, entry ->
        NumberSuffix(phrase, BigDecimal.ONE.movePointRight(checkNotNull(entry.number)), standsAlone = false)
    } + words.map("letters-alone") { phrase, entry ->
        NumberSuffix(phrase, BigDecimal.ONE.movePointRight(checkNotNull(entry.number)), standsAlone = true)
    }

    fun isSuffix(text: String): Boolean = numberSuffixes.any { it.text == text }

    val months: Map<String, Int> = numbersOf("month")
    val weekdays: Map<String, Int> = numbersOf("weekday")

    /** How numbers and dates are written where most people speak this language. */
    val locale: LocaleData by lazy {
        val fields = words.text("locale").split(" ")
        LocaleData(
            region = fields[0],
            decimalSeparator = fields[1].single(),
            groupSeparator = fields[2].single().let { if (it == SPACE_SIGN) '\u00a0' else it },
            dateOrder = when (fields[3]) {
                "month" -> DateOrder.MonthFirst
                "day" -> DateOrder.DayFirst
                else -> DateOrder.YearFirst
            },
            is24Hour = fields[4] == "24",
            hasPairs = fields.last() == "pairs",
        )
    }

    /** The words mean the same as the international name after the key. */
    private fun functionsOf(key: String, isAfter: Boolean) = words.map(key) { phrase, entry ->
        val known = functionNames.first { it.phrase == entry.argument }
        FunctionName(phrase, known.function, known.lastArgument, isAfter = isAfter)
    }

    private fun powersOf(key: String) = words.map(key) { phrase, entry ->
        PowerWord(phrase, checkNotNull(entry.number))
    }

    private fun numbersOf(key: String): Map<String, Int> =
        words.map(key) { phrase, entry -> phrase.lowercase() to checkNotNull(entry.number) }.toMap()

    private companion object {
        const val EXACT = "!"
        const val SPACE_SIGN = '_'
        val dozen = BigDecimal(12)
        val hundred = BigDecimal(100)
        val thousand = BigDecimal(1000)
        val twenty = BigDecimal(20)
        val caseSensitiveRoles = setOf("iso-separator", "iso-utc")
        val operatorKeys = mapOf(
            "plus" to Operator.Add,
            "minus" to Operator.Subtract,
            "times" to Operator.Multiply,
            "divided-by" to Operator.Divide,
            "to-the-power-of" to Operator.Power,
        )

        /** Lines that name no role. */
        val otherKeys = operatorKeys.keys +
            setOf("function", "function-after") +
            setOf("exponent-after", "exponent-before", "number", "myriad", "dozen", "part", "letters") +
            setOf("letters-alone", "month", "weekday", "locale", "latin", "plural", "date", "time", "moment") +
            setOf("ahead", "passed", "place", "place-ending")

        fun kindOf(value: BigDecimal): NumberWordKind = when {
            value >= thousand -> NumberWordKind.Scale
            value > hundred -> NumberWordKind.Hundreds
            value.compareTo(hundred) == 0 -> NumberWordKind.Hundred
            value >= twenty && value.remainder(BigDecimal.TEN).signum() == 0 -> NumberWordKind.Ten
            else -> NumberWordKind.Unit
        }
    }
}
