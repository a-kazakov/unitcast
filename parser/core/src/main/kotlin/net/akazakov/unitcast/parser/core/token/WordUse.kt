package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.Operator as MathOperator

/** One of the things that a phrase of the language pack can stand for. */
internal sealed interface WordUse {
    /** `false` if a phrase after digits is more likely to be a unit. */
    val followsDigits: Boolean get() = true

    class Role(
        val role: WordRole,
        val value: Int?,
        /** The only accepted form, or `null` if case does not matter. */
        val exactKey: String?,
        override val followsDigits: Boolean,
    ) : WordUse

    class Operator(val operator: MathOperator, override val followsDigits: Boolean) : WordUse

    class PowerSuffix(val exponent: Int) : WordUse

    class PowerPrefix(val exponent: Int) : WordUse

    class Function(val name: FunctionName) : WordUse

    /** The name of a function that follows its argument. */
    class FunctionSuffix(val name: FunctionName) : WordUse

    class Mathematical(val constant: Constant) : WordUse

    class Number(val word: NumberWord) : WordUse

    class Month(val number: Int) : WordUse

    class Weekday(val number: Int) : WordUse
}

/** A [use] of the phrase with this [key], which is in lower case. */
internal class KnownPhrase(val key: String, val use: WordUse)

/** All uses of each phrase of a language pack, by the folded key of the phrase. */
internal fun wordUses(language: LanguagePack): Map<String, List<KnownPhrase>> {
    val roles =
        language.roles.map { word ->
            val exactKey = if (word.caseSensitive) phraseKey(word.phrase) else null
            word.phrase to WordUse.Role(word.role, word.value, exactKey, word.followsDigits)
        }
    val arithmetic =
        language.operators.map { it.phrase to WordUse.Operator(it.operator, it.followsDigits) } +
            language.powerSuffixes.map { it.phrase to WordUse.PowerSuffix(it.exponent) } +
            language.powerPrefixes.map { it.phrase to WordUse.PowerPrefix(it.exponent) } +
            language.functions.map {
                it.phrase to if (it.isAfter) WordUse.FunctionSuffix(it) else WordUse.Function(it)
            } +
            language.constants.map { it.phrase to WordUse.Mathematical(it.constant) }
    val calendar =
        language.calendar.months.map { it.key to WordUse.Month(it.value) } +
            language.calendar.weekdays.map { it.key to WordUse.Weekday(it.value) }
    val numbers = language.numberWords.map { it.text to WordUse.Number(it) }
    return (roles + arithmetic + calendar + numbers)
        .map { (phrase, use) -> KnownPhrase(phraseKey(phrase).lowercase(), use) }.groupBy { foldedKey(it.key) }
}
