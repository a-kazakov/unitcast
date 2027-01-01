package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.ConstantName
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.LanguageWords
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import net.akazakov.unitcast.parser.core.language.PrintedWords
import net.akazakov.unitcast.parser.core.language.ZoneNames
import net.akazakov.unitcast.parser.core.tree.Notation
import java.time.LocalDate
import java.util.concurrent.ConcurrentHashMap

/** The codes of all languages with data. The first one is there for users who speak none of them. */
public val languageCodes: List<String> by lazy { languageLines.map { it.first() } }

/** Other codes of these languages: those that Android had before, and those of others that are read as one of them. */
public val otherLanguageCodes: Map<String, String> by lazy {
    languageLines.flatMap { line -> line.drop(1).map { it to line.first() } }.toMap()
}

private val languageLines: List<List<String>> by lazy {
    LanguageFiles.read("languages.txt").trim().lines().map { it.split(" ") }
}

/** How numbers and dates are usually written in the language with this [code]. */
public fun localeOf(code: String): LocaleData = locales.computeIfAbsent(code) { Language(it).locale }

private val locales = ConcurrentHashMap<String, LocaleData>()

private const val YEAR_DIGITS = 4

private fun WordLines.dateText(date: LocalDate): String = text("date")
    .replace("{day}", date.dayOfMonth.toString())
    .replace("{month}", all("month").first { it.number == date.monthValue }.phrases.first())
    .replace("{number}", date.monthValue.toString())
    .replace("{year}", date.year.toString().padStart(YEAR_DIGITS, '0'))

private fun WordLines.timeText(digits: String, isBeforeNoon: Boolean): String {
    val half = all(if (isBeforeNoon) "before-noon" else "after-noon").first().phrases.first()
    return text("time").replace("{time}", digits).replace("{half}", half)
}

/** The role of the words for it. */
private val Notation.key: String
    get() = when (this) {
        Notation.Roman -> "roman"
        Notation.Fraction -> "fraction"
    }

/**
 * The words of all [active] languages, the most important one first, and those of the language that is [shown] in the
 * parsed line and the answers, which may be another one. All of them are codes of [languageCodes].
 */
public class LanguageSet(active: List<String>, shown: String) : LanguagePack {
    private val typed = active.map(::Language)
    override val languages: List<LanguageWords> get() = typed
    private val shownLanguage = typed.find { it.code == shown } ?: Language(shown)

    /** Every way to write a unit. */
    public val spellings: List<UnitSpelling> = typed.flatMap { it.spellings }

    override val units: UnitWords = shownLanguage.unitWords

    /** Every way to write a unit in the shown language, if a query can have it. */
    public val shownSpellings: List<UnitSpelling> get() = typed.find { it === shownLanguage }?.spellings.orEmpty()

    /** The words for units that a query can have: those that are shown, if this language is active. */
    public val typedUnits: UnitWords = (typed.find { it === shownLanguage } ?: typed.first()).unitWords

    /** What people call each unit, by its id, if they do not think of its versions: a gallon, whatever its size is. */
    public val plainNames: Map<String, String> get() = (typed.find { it === shownLanguage } ?: typed.first()).plainNames

    /** The words of answers that the parsed line does not have. */
    public val answers: AnswerWords = AnswerWords(shownLanguage.words, shownLanguage.plurals)

    override val functions: List<FunctionName> = functionNames
    override val constants: List<ConstantName> = constantNames
    override val numberSyntax: NumberSyntax =
        NumberSyntax(exponentMarks = listOf('e', 'E'), radixPrefixes = mapOf('x' to 16, 'b' to 2, 'o' to 8))
    override val zones: ZoneNames = LocalZones(typed.associate { it.code to it.places }, shownLanguage.places)
    override val ignoredEndings: Set<String> = setOf("=", "?")
    override val printed: PrintedWords = shownLanguage.words.let { words ->
        PrintedWords(
            date = { words.dateText(it) },
            time = { digits, isBeforeNoon -> words.timeText(digits, isBeforeNoon) },
            moment = { date, time -> words.text("moment").replace("{date}", date).replace("{time}", time) },
            percent = words.all("percent").last().phrases.first(),
            timestamp = words.all("unix").first().phrases.first(),
            numberBase = words.all("base").first().phrases.first(),
            day = words.all("which-weekday").first().phrases.first(),
            notation = { notation -> words.all(notation.key).first().phrases.first() },
        )
    }
}
