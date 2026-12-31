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
public val languageCodes: List<String> by lazy { languageLines.map { it.first() } }

/** Other codes of these languages: those that Android had before, and those of others that are read as one of them. */
public val otherLanguageCodes: Map<String, String> by lazy {
    languageLines.flatMap { line -> line.drop(1).map { it to line.first() } }.toMap()
}

private val languageLines: List<List<String>> by lazy {
    LanguageFiles.read("languages.txt").trim().lines().map { it.split(" ") }
}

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
 * before the same word of a later one. A sign of a later one gives way to a unit and to the word of a rule, a number to
 * a unit, and a day or a month gives way to the word of a rule in any other language.
 */
public class LanguageSet(active: List<String>, shown: String) : LanguagePack {
    private val languages = active.map(::Language)
    private val shownLanguage = languages.find { it.code == shown } ?: Language(shown)

    /** Every way to write a unit. */
    public val spellings: List<UnitSpelling> = inOrder({ it.spellings }) { spelling, before, _ ->
        val text = if (before.isEmpty()) "" else spelling.text.lowercase()
        if (before.any { text in it.unitTexts || it.isSuffix(text) }) spelling.asLater() else spelling
    }

    override val units: UnitWords = shownLanguage.unitWords

    /** The words for units that a query can have: those that are shown, if this language is active. */
    public val typedUnits: UnitWords = (languages.find { it === shownLanguage } ?: languages.first()).unitWords

    /** The words of answers that the parsed line does not have. */
    public val answers: AnswerWords = AnswerWords(shownLanguage.words, shownLanguage.plurals)

    override val roles: List<RoleWord> = inOrder({ it.roles }) { word, before, _ -> word.behind(before) }
    override val operators: List<OperatorWord> =
        inOrder({ it.operators }) { word, before, _ ->
            val isUnit = before.any { it.hasUnit(word.phrase) }
            OperatorWord(word.phrase, word.operator, followsDigits = !isUnit)
                .takeIf { before.none { word.phrase in it.ruleWords } }
        }
    override val powerSuffixes: List<PowerWord> = languages.flatMap { it.powerSuffixes }
    override val powerPrefixes: List<PowerWord> = languages.flatMap { it.powerPrefixes }
    override val functions: List<FunctionName> = functionNames + languages.flatMap { it.functions }
    override val constants: List<ConstantName> = constantNames
    override val numberWords: List<NumberWord> =
        inOrder({ it.numberWords }) { word, before, _ -> word.behind(before) }
    override val numberSuffixes: List<NumberSuffix> = inOrder({ it.numberSuffixes }) { suffix, before, _ ->
        val isUnit = before.any { suffix.text.lowercase() in it.unitTexts }
        val isWord = before.any { language -> language.numberWords.any { it.text == suffix.text } }
        when {
            isWord -> null
            isUnit -> NumberSuffix(suffix.text, suffix.factor, standsAlone = false)
            else -> suffix
        }
    }
    override val numberSyntax: NumberSyntax =
        NumberSyntax(exponentMarks = listOf('e', 'E'), radixPrefixes = mapOf('x' to 16, 'b' to 2, 'o' to 8))
    override val calendar: CalendarWords = CalendarWords(
        daysOf { it.months },
        daysOf { it.weekdays },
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

    /** A word between two values gives way to its other roles and to a unit of the [languages] before its own. */
    private fun RoleWord.behind(languages: List<Language>): RoleWord? {
        val others = languages.flatMap { it.relations[phrase].orEmpty() }
        return when {
            role.id !in relationKeys -> this
            others.isNotEmpty() && role.id !in others -> null
            languages.none { it.hasUnit(phrase) } -> this
            else -> RoleWord(phrase, role, value, caseSensitive, followsDigits = false)
        }
    }

    /** After digits, a number word gives way to a unit and to the short form of a large number. */
    private fun NumberWord.behind(languages: List<Language>): NumberWord? = when {
        languages.any { text in it.unitForms } -> null

        languages.any { it.hasUnit(text) || it.isSuffix(text) } ->
            NumberWord(text, value, kind, followsDigits = false)

        else -> this
    }

    private fun daysOf(words: (Language) -> Map<String, Int>): Map<String, Int> =
        inOrder({ words(it).entries }) { word, before, after ->
            word.takeIf {
                (before + after).none { word.key in it.ruleWords } && constantNames.none { it.phrase == word.key }
            }
        }.asReversed().associate { it.toPair() }

    /** The [words] of all languages. What is left of each one depends on the languages before and after its own. */
    private fun <T : Any> inOrder(
        words: (Language) -> Collection<T>,
        change: (word: T, before: List<Language>, after: List<Language>) -> T?,
    ): List<T> = languages.flatMapIndexed { index, language ->
        val before = languages.take(index)
        val after = languages.drop(index + 1)
        words(language).mapNotNull { change(it, before, after) }
    }
}
