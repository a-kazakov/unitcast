package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.CalendarWords
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguageWords
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.language.OperatorWord
import net.akazakov.unitcast.parser.core.language.PowerWord
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.Operator
import java.math.BigDecimal

private val common = LanguageFiles("common")

/** The language whose names of units and places stand in for those that another one does not have. */
internal const val ENGLISH = "en"

private val englishUnits by lazy { UnitLines(LanguageFiles(ENGLISH).lines("names.txt")) }
private val latinUnits by lazy { UnitLines(common.lines("latin.txt")) }

/** Everything that the data files say about the language with this [code]. */
internal class Language(override val code: String) : LanguageWords {
    private val files = LanguageFiles(code)
    val words: WordLines = WordLines(files.lines("calendar.txt") + files.lines("words.txt") + common.lines("words.txt"))
    val unitLines: UnitLines = UnitLines(
        common.lines("units.txt") + files.lines("names.txt") + files.lines("units.txt"),
        if (code == ENGLISH) null else UnitLines.Fallback(englishUnits, latinUnits, "latin" in words.keys),
    )
    val places: LocalPlaces = LocalPlaces(files, words)
    val plurals: PluralRules = PluralRules(words.all("plural").associate { checkNotNull(it.argument) to it.text })
    val unitWords: UnitWords = UnitWords(unitLines, plurals)

    /**
     * The word for each unit, by its id, that says nothing about other versions of the unit: the name in CLDR, and the
     * first form in English.
     */
    val plainNames: Map<String, String> by lazy {
        val lines = if (code == ENGLISH) unitLines else UnitLines(files.lines("units.txt"))
        lines.names.associate { it.id to (it.forms.firstOrNull()?.text?.takeIf { code == ENGLISH } ?: it.name.usual) }
    }

    override val roles: List<RoleWord> = (words.keys - otherKeys).flatMap { key ->
        words.map(key) { phrase, entry ->
            val exact = phrase.removePrefix(EXACT)
            RoleWord(exact, WordRole(key), entry.number, caseSensitive = exact != phrase || key in caseSensitiveRoles)
        }
    } + percentQuestions()
    val spellings: List<UnitSpelling> by lazy { SpellingBuilder(code, unitLines, unitWords, words.phrases()).spellings }
    override val operators: List<OperatorWord> =
        operatorKeys.flatMap { (key, operator) -> words.map(key) { phrase, _ -> OperatorWord(phrase, operator) } }
    override val functions: List<FunctionName> = functionsOf("function", isAfter = false) +
        functionsOf("function-after", isAfter = true)
    override val powerSuffixes: List<PowerWord> = powersOf("exponent-after")
    override val powerPrefixes: List<PowerWord> = powersOf("exponent-before")
    override val numberWords: List<NumberWord> = words.map("number") { phrase, entry ->
        val value = BigDecimal(checkNotNull(entry.argument))
        NumberWord(phrase, value, kindOf(value))
    } + words.map("myriad") { phrase, entry ->
        NumberWord(phrase, BigDecimal(checkNotNull(entry.argument)), NumberWordKind.Myriad)
    } + words.map("dozen") { phrase, _ -> NumberWord(phrase, dozen, NumberWordKind.Dozen) } +
        words.map("part") { phrase, entry ->
            NumberWord(phrase, BigDecimal(checkNotNull(entry.argument)), NumberWordKind.Fraction)
        }

    /** The argument is a power of ten. Only the first letter of all is clear without a unit. */
    override val numberSuffixes: List<NumberSuffix> = words.map("letters") { phrase, entry ->
        NumberSuffix(phrase, BigDecimal.ONE.movePointRight(checkNotNull(entry.number)), standsAlone = false)
    } + words.map("letters-alone") { phrase, entry ->
        NumberSuffix(phrase, BigDecimal.ONE.movePointRight(checkNotNull(entry.number)), standsAlone = true)
    }

    override val calendar: CalendarWords = CalendarWords(numbersOf("month"), numbersOf("weekday"))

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

    /**
     * People type the sign as often as the word, so the questions with the word have a form with the sign too, with or
     * without a space next to it.
     */
    private fun percentQuestions(): List<RoleWord> {
        val names = words.all("percent").flatMap { it.phrases }.filterNot { '%' in it }.sortedByDescending { it.length }
        val name = Regex(names.joinToString("|", "(?<![\\p{L}\\p{M}])(?:", ")(?![\\p{L}\\p{M}])") { Regex.escape(it) })
        return percentKeys.flatMap { key ->
            words.map(key) { phrase, _ -> name.replace(phrase, "%") }
                .filter { '%' in it }
                .flatMap { setOf(it, it.replace(" %", "%"), it.replace("% ", "%")) }
                .distinct()
                .map { RoleWord(it, WordRole(key)) }
        }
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

        /** The questions about a part of something. */
        val percentKeys = listOf("share", "share-of", "share-after", "percent-change")

        /** Lines that name no role. */
        val otherKeys = operatorKeys.keys +
            setOf("function", "function-after") +
            setOf("exponent-after", "exponent-before", "number", "myriad", "dozen", "part", "letters") +
            setOf("letters-alone", "month", "weekday", "locale", "latin", "plural", "date", "time", "moment") +
            setOf("ahead", "passed", "day", "place", "place-ending")

        fun kindOf(value: BigDecimal): NumberWordKind = when {
            value >= thousand -> NumberWordKind.Scale
            value > hundred -> NumberWordKind.Hundreds
            value.compareTo(hundred) == 0 -> NumberWordKind.Hundred
            value >= twenty && value.remainder(BigDecimal.TEN).signum() == 0 -> NumberWordKind.Ten
            else -> NumberWordKind.Unit
        }
    }
}
