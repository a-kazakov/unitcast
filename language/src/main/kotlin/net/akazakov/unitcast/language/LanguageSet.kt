package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling
import net.akazakov.unitcast.parser.core.language.CalendarWords
import net.akazakov.unitcast.parser.core.language.ConstantName
import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.OperatorWord
import net.akazakov.unitcast.parser.core.language.PowerWord
import net.akazakov.unitcast.parser.core.language.PrintedWords
import net.akazakov.unitcast.parser.core.language.RoleWord
import net.akazakov.unitcast.parser.core.language.ZoneNames
import java.time.LocalDate

/** The codes of all languages with data. The first one is there for users who speak none of them. */
public val languageCodes: List<String> by lazy { LanguageFiles.read("languages.txt").trim().split(" ") }

/** How numbers and dates are usually written in the language with this [code]. */
public fun localeOf(code: String): LocaleData = Language(code).locale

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

/**
 * The words of all [active] languages together, and those of the language that is [shown] in the parsed line and the
 * answers, which may be another one. All of them are codes of [languageCodes]. A word of an earlier language goes
 * before the same word of a later one.
 */
public class LanguageSet(active: List<String>, shown: String) : LanguagePack {
    private val languages = active.map(::Language)
    private val shownLanguage = languages.find { it.code == shown } ?: Language(shown)

    /** Every way to write a unit. */
    public val spellings: List<UnitSpelling> =
        languages.flatMap { SpellingBuilder(it.unitLines, it.unitWords).spellings }

    override val units: UnitWords = shownLanguage.unitWords

    /** The words for units that a query can have: those that are shown, if this language is active. */
    public val typedUnits: UnitWords = (languages.find { it === shownLanguage } ?: languages.first()).unitWords

    /** The words of answers that the parsed line does not have. */
    public val answers: AnswerWords = AnswerWords(shownLanguage.words, shownLanguage.plurals)

    override val roles: List<RoleWord> = languages.flatMap { it.roles }
    override val operators: List<OperatorWord> = languages.flatMap { it.operators }
    override val powerSuffixes: List<PowerWord> = languages.flatMap { it.powerSuffixes }
    override val powerPrefixes: List<PowerWord> = languages.flatMap { it.powerPrefixes }
    override val functions: List<FunctionName> = functionNames + languages.flatMap { it.functions }
    override val constants: List<ConstantName> = constantNames
    override val numberWords: List<NumberWord> = languages.flatMap { it.numberWords }
    override val numberSuffixes: List<NumberSuffix> = languages.flatMap { it.numberSuffixes }
    override val numberSyntax: NumberSyntax =
        NumberSyntax(exponentMarks = listOf('e', 'E'), radixPrefixes = mapOf('x' to 16, 'b' to 2, 'o' to 8))
    override val calendar: CalendarWords = CalendarWords(
        languages.asReversed().fold(emptyMap()) { all, language -> all + language.months },
        languages.asReversed().fold(emptyMap()) { all, language -> all + language.weekdays },
    )
    override val zones: ZoneNames = LocalZones(languages.map { it.places }, shownLanguage.places)
    override val ignoredEndings: Set<String> = setOf("=", "?")
    override val printed: PrintedWords = shownLanguage.words.let { words ->
        PrintedWords(
            date = { words.dateText(it) },
            time = { digits, isBeforeNoon -> words.timeText(digits, isBeforeNoon) },
            moment = { date, time -> words.text("moment").replace("{date}", date).replace("{time}", time) },
            percent = words.all("percent").last().phrases.first(),
            timestamp = words.all("unix").first().phrases.first(),
            numberBase = words.all("base").first().phrases.first(),
        )
    }
}
