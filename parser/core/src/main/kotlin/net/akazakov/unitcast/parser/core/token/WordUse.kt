package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.FunctionName
import net.akazakov.unitcast.parser.core.language.LanguagePack
import net.akazakov.unitcast.parser.core.language.LanguageWords
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.tree.Constant
import net.akazakov.unitcast.parser.core.tree.Operator as MathOperator

/** One of the things that a phrase of the language pack can stand for. Equal ones have the same [id]. */
internal sealed class WordUse(val id: String) {
    class Role(
        val role: WordRole,
        val value: Int?,
        /** The only accepted form, or `null` if case does not matter. */
        val exactKey: String?,
    ) : WordUse(listOfNotNull(role.id, value).joinToString(" "))

    class Operator(val operator: MathOperator) : WordUse(operator.name)

    class PowerSuffix(val exponent: Int) : WordUse("$exponent after")

    class PowerPrefix(val exponent: Int) : WordUse("$exponent before")

    class Function(val name: FunctionName) : WordUse(name.function.name)

    /** The name of a function that stands after its argument. */
    class FunctionSuffix(val name: FunctionName) : WordUse("${name.function.name} after")

    class Mathematical(val constant: Constant) : WordUse(constant.name)

    class Number(val word: NumberWord) :
        WordUse(if (word.kind == NumberWordKind.Fraction) "1/${word.value}" else word.value.toPlainString())

    class Month(val number: Int) : WordUse("date $number")

    class Weekday(val number: Int) : WordUse("weekday $number")
}

/** A [use] of the phrase with this [key], which is in lower case, in one [language] or, if it is `null`, in all. */
internal class KnownPhrase(val key: String, val use: WordUse, val language: String?)

/** All uses of each phrase of a language pack, by the folded key of the phrase. */
internal fun wordUses(pack: LanguagePack): Map<String, List<KnownPhrase>> {
    val shared = pack.functions.map { it.phrase to WordUse.Function(it) } +
        pack.constants.map { it.phrase to WordUse.Mathematical(it.constant) }
    return (
        pack.languages.flatMap { language -> usesIn(language).map { it to language.code } } +
            shared.map { it to null }
        )
        .map { (known, code) -> KnownPhrase(phraseKey(known.first).lowercase(), known.second, code) }
        .groupBy { foldedKey(it.key) }
}

private fun usesIn(language: LanguageWords): List<Pair<String, WordUse>> {
    val roles = language.roles.map { word ->
        word.phrase to WordUse.Role(word.role, word.value, if (word.caseSensitive) phraseKey(word.phrase) else null)
    }
    val arithmetic =
        language.operators.map { it.phrase to WordUse.Operator(it.operator) } +
            language.powerSuffixes.map { it.phrase to WordUse.PowerSuffix(it.exponent) } +
            language.powerPrefixes.map { it.phrase to WordUse.PowerPrefix(it.exponent) } +
            language.functions.map {
                it.phrase to if (it.isAfter) WordUse.FunctionSuffix(it) else WordUse.Function(it)
            }
    val calendar =
        language.calendar.months.map { it.key to WordUse.Month(it.value) } +
            language.calendar.weekdays.map { it.key to WordUse.Weekday(it.value) }
    return roles + arithmetic + calendar + language.numberWords.map { it.text to WordUse.Number(it) }
}
