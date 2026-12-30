package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.MathFunction

/** One of the things that a phrase of the language pack can stand for. */
internal sealed interface WordUse {
    class Role(
        val role: WordRole,
        val value: Int?,
        /** The only accepted form, or `null` if case does not matter. */
        val exactKey: String?,
    ) : WordUse

    class Operator(val operator: net.akazakov.unitcast.parser.core.tree.Operator) : WordUse

    class PowerSuffix(val exponent: Int) : WordUse

    class PowerPrefix(val exponent: Int) : WordUse

    class Function(val function: MathFunction) : WordUse

    class Mathematical(val constant: Constant) : WordUse

    class Number(val word: NumberWord) : WordUse

    class Month(val number: Int) : WordUse

    class Weekday(val number: Int) : WordUse
}

/** All uses of each phrase of a language pack, by the lower-case key of the phrase. */
internal fun wordUses(language: LanguagePack): Map<String, List<WordUse>> {
    val roles =
        language.roles.map { word ->
            val exactKey = if (word.caseSensitive) phraseKey(word.phrase) else null
            word.phrase to WordUse.Role(word.role, word.value, exactKey)
        }
    val arithmetic =
        language.operators.map { it.phrase to WordUse.Operator(it.operator) } +
            language.powerSuffixes.map { it.phrase to WordUse.PowerSuffix(it.exponent) } +
            language.powerPrefixes.map { it.phrase to WordUse.PowerPrefix(it.exponent) } +
            language.functions.map { it.phrase to WordUse.Function(it.function) } +
            language.constants.map { it.phrase to WordUse.Mathematical(it.constant) }
    val calendar =
        language.calendar.months.map { it.key to WordUse.Month(it.value) } +
            language.calendar.weekdays.map { it.key to WordUse.Weekday(it.value) }
    val numbers = language.numberWords.map { it.text to WordUse.Number(it) }
    return (roles + arithmetic + calendar + numbers).groupBy({ phraseKey(it.first).lowercase() }, { it.second })
}
