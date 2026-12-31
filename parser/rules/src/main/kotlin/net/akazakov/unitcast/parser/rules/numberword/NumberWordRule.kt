package net.akazakov.unitcast.parser.rules.numberword

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.RulePart

/**
 * Numbers in words, roles `article`, `and`, `and-half`, `decimal-mark` and `decimals-after`. The number words are data
 * of the language.
 *
 * | Text | Result |
 * |---|---|
 * | `one hundred and five`, `twenty-five`, `fifteen hundred` | a number; scales have to get smaller |
 * | `a hundred`, `a dozen` | one of them |
 * | `3 hundred`, `2.5 million` | digits times the words |
 * | `three point one four` | a decimal; the role `decimal-mark` and single digits follow |
 * | `half`, `a quarter`, `two thirds` | a division |
 * | `half a` before a unit or a multiple | a half; the article belongs to the phrase |
 * | `two and a half`, `2 and a half`, `2 and-half` | a sum |
 * | `half a million`, `two and a half million` | the part or the sum times the multiple |
 * | `a million and a half` | a part of the multiple, from a thousand on |
 * | `2 million 5` | 2.5 million, if the word has the role `decimals-after`, for as many digits as its number says |
 *
 * Takes as many words as possible, but the last one can also be the unit. Words that do not continue the number are
 * left to the rest of the query, so `five six` lacks an operator.
 */
public object NumberWordRule : ContextRule {
    internal val article = WordRole("article")
    internal val and = WordRole("and")
    internal val andHalf = WordRole("and-half")
    internal val decimalMark = WordRole("decimal-mark")
    internal val decimalsAfter = WordRole("decimals-after")

    override val id: String = "number-word"

    override val parts: List<RulePart> =
        listOf(
            LiteralPart(setOf(article, and, andHalf, decimalMark, decimalsAfter), ::readNumbers),
        )

    /** The longest number, and the one without its last word if that can be the unit after it. */
    private fun readNumbers(scope: LiteralScope): List<LiteralMatch> {
        val longest = NumberPhraseReader(scope).read() ?: return emptyList()
        val last = longest.end - 1
        val isUnit = last > scope.start && scope.unitNamesAt(last).isNotEmpty()
        val shorter = if (isUnit) NumberPhraseReader(scope, limit = last).read() else null
        return listOfNotNull(longest, shorter?.takeIf { it.end == last })
    }
}
