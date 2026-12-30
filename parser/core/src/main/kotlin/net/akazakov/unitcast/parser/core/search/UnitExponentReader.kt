package net.akazakov.unitcast.parser.core.search

import net.akazakov.unitcast.parser.core.token.QueryWords
import net.akazakov.unitcast.parser.core.token.Token
import net.akazakov.unitcast.parser.core.token.TokenList
import net.akazakov.unitcast.parser.core.token.WordUse

/** The exponent of a unit, up to the token [end]. */
internal class Exponent(
    val end: Int,
    /** `null` if the number is too large. */
    val value: Int?,
)

/** Reads what stands after the name of a unit to raise it to a power. */
internal class UnitExponentReader(private val tokens: TokenList, private val words: QueryWords) {
    /** The exponent at [index] in one of its forms, or `null` if there is none. */
    fun exponentAt(index: Int): Exponent? {
        val token = tokens[index]
        val word = words.find<WordUse.PowerSuffix, Int>(index) { it.exponent }
        return when {
            tokens.isSymbol(index, "^") -> signedExponentAt(index + 1)
            token is Token.Superscript -> Exponent(index + 1, token.exponent)
            word != null -> Exponent(word.end, word.value)
            isAttachedDigit(index) -> Exponent(index + 1, tokens[index].text.toInt())
            else -> null
        }
    }

    private fun signedExponentAt(index: Int): Exponent? {
        val isNegative = tokens.isSymbol(index, "-") && !tokens[index + 1].spaceBefore
        val digits = tokens[if (isNegative) index + 1 else index] as? Token.Number
        return digits?.takeIf { it.isPlainInteger }?.let {
            val value = it.digits.toIntOrNull()
            if (isNegative) Exponent(index + 2, value?.unaryMinus()) else Exponent(index + 1, value)
        }
    }

    /** One digit without a space after the letters, unless it is the number of a following quantity. */
    private fun isAttachedDigit(index: Int): Boolean {
        val digit = tokens[index] as? Token.Number
        val next = tokens[index + 1]
        return digit != null &&
            !digit.spaceBefore &&
            digit.text.singleOrNull() in '2'..'9' &&
            tokens[index - 1] is Token.Word &&
            !(next is Token.Word && !next.spaceBefore)
    }
}
