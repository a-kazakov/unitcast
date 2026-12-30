package net.akazakov.unitcast.parser.rules.numberword

import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.ContextRule
import net.akazakov.unitcast.parser.core.rule.LiteralPart
import net.akazakov.unitcast.parser.core.rule.RulePart

/**
 * Numbers in words, roles `article`, `and`, `and-half` and `decimal-mark`. The number words are data of the language.
 *
 * | Text | Result |
 * |---|---|
 * | `one hundred and five`, `twenty-five`, `fifteen hundred` | a number; scales have to get smaller |
 * | `a hundred`, `a dozen` | one of them |
 * | `3 hundred`, `2.5 million` | digits times the words |
 * | `three point one four` | a decimal; the role `decimal-mark` and single digits follow |
 * | `half`, `a quarter`, `two thirds` | a division |
 * | `half a` before a unit or a multiple | a half; the article is part of the phrase |
 * | `two and a half`, `2 and a half`, `2 and-half` | a sum |
 * | `half a million`, `two and a half million` | the part or the sum times the multiple |
 *
 * Always takes as many words as possible. Words that do not continue the number are left to the rest of the
 * query, so `five six` lacks an operator.
 */
public object NumberWordRule : ContextRule {
    internal val article = WordRole("article")
    internal val and = WordRole("and")
    internal val andHalf = WordRole("and-half")
    internal val decimalMark = WordRole("decimal-mark")

    override val id: String = "number-word"

    override val parts: List<RulePart> =
        listOf(
            LiteralPart(setOf(article, and, andHalf, decimalMark)) { scope ->
                listOfNotNull(
                    NumberPhraseReader(scope).read(),
                )
            },
        )
}
