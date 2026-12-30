package net.akazakov.unitcast.parser.rules.numberword

import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import java.math.BigDecimal

/** Reads the longest number in words at the start of a [scope]. */
internal class NumberPhraseReader(private val scope: LiteralScope) {
    private val algebra = scope.context.algebra

    fun read(): LiteralMatch? {
        val article = scope.roleAt(scope.start, NumberWordRule.article)
        val first = article?.end ?: scope.start
        val word = scope.numberWordAt(first)
        return when {
            word == null -> readDigits()
            word.kind == NumberWordKind.Fraction -> readPart(first, word, hasArticle = article != null)
            article != null && word.kind !in multiples -> null
            else -> readCardinal(first, startsWithOne = article != null)
        }
    }

    /** Digits and then words that multiply them. */
    private fun readDigits(): LiteralMatch? {
        val number = scope.token(scope.start) as? Token.Number
        var end = scope.start + 1
        var value = number?.value ?: BigDecimal.ONE
        while (true) {
            value *= multipleAt(end) ?: break
            end++
        }
        val phrase = if (number == null) null else readSum(value, end)
        return phrase?.takeIf { it.end > scope.start + 1 }
    }

    private fun multipleAt(index: Int): BigDecimal? = scope.numberWordAt(index)?.takeIf { it.kind in multiples }?.value

    /** One part, such as a half. An article between it and a unit or a multiple belongs to it. */
    private fun readPart(index: Int, word: NumberWord, hasArticle: Boolean): LiteralMatch {
        val article = scope.roleAt(index + 1, NumberWordRule.article)?.takeIf { !hasArticle }
        val end = article?.end?.takeIf { scope.unitNamesAt(it).isNotEmpty() || multipleAt(it) != null } ?: (index + 1)
        return multiplied(end, partOf(BigDecimal.ONE, word, scope.start, end))
    }

    /** The [number] up to the token [end] times the word after it, if that is a multiple. */
    private fun multiplied(end: Int, number: Outcome): LiteralMatch {
        val multiple = multipleAt(end) ?: return LiteralMatch(end, number)
        return LiteralMatch(end + 1, number.then { algebra.multiply(it, number(multiple, end, end + 1)) })
    }

    private fun readCardinal(first: Int, startsWithOne: Boolean): LiteralMatch {
        val cardinal = Cardinal()
        if (startsWithOne) cardinal.startWithOne()
        var end = first
        var next = wordAfter(first, cardinal)
        while (next != null && cardinal.accept(next.value)) {
            end = next.end
            next = wordAfter(end, cardinal)
        }
        val part = next?.takeIf { it.value.kind == NumberWordKind.Fraction && cardinal.last in countable }
        return when {
            part != null -> multiplied(part.end, partOf(cardinal.value, part.value, scope.start, part.end))
            else -> readDecimals(cardinal.value, end) ?: readSum(cardinal.value, end)
        }
    }

    /** The number word at [index], or the one after a hyphen or after a word that only connects. */
    private fun wordAfter(index: Int, cardinal: Cardinal): WordMatch<NumberWord>? {
        val hyphen = scope.token(index)
        val isHyphen = index > scope.start && hyphen is Token.Symbol && hyphen.text == "-" && !hyphen.spaceBefore
        val connector = scope.roleAt(index, NumberWordRule.and)?.takeIf { cardinal.last in connectable }
        val position = when {
            isHyphen && !scope.token(index + 1).spaceBefore -> index + 1
            connector != null && scope.numberWordAt(connector.end)?.kind in countable -> connector.end
            else -> index
        }
        return scope.numberWordAt(position)?.let { WordMatch(position + 1, it) }
    }

    /** Digits in words after a decimal mark. */
    private fun readDecimals(whole: BigDecimal, index: Int): LiteralMatch? {
        val mark = scope.roleAt(index, NumberWordRule.decimalMark) ?: return null
        var end = mark.end
        var value = whole
        var place = BigDecimal.ONE
        while (true) {
            val digit = scope.numberWordAt(end)?.takeIf { it.kind == NumberWordKind.Unit && it.value < BigDecimal.TEN }
            place = place.movePointLeft(1)
            value += place * (digit ?: break).value
            end++
        }
        return if (end == mark.end) null else LiteralMatch(end, Outcome.Accepted(number(value, scope.start, end)))
    }

    /** The number itself, or the sum of it and one part: two and a half. */
    private fun readSum(whole: BigDecimal, end: Int): LiteralMatch {
        val number = number(whole, scope.start, end)
        val and = scope.roleAt(end, NumberWordRule.and)
        val article = and?.let { scope.roleAt(it.end, NumberWordRule.article) }
        val index = article?.end ?: and?.end
        val part = index?.let { scope.numberWordAt(it) }?.takeIf { it.kind == NumberWordKind.Fraction }
        return if (part == null) {
            LiteralMatch(end, Outcome.Accepted(number))
        } else {
            val outcome = partOf(BigDecimal.ONE, part, index, index + 1).then { algebra.add(number, it) }
            multiplied(index + 1, outcome)
        }
    }

    private fun partOf(count: BigDecimal, part: NumberWord, start: Int, end: Int): Outcome =
        algebra.divide(number(count, start, end), number(part.value, start, end))

    private fun number(value: BigDecimal, start: Int, end: Int): Operand = Operand.number(value, scope.span(start, end))

    private companion object {
        /** Words that can follow digits or an article. */
        val multiples = setOf(NumberWordKind.Hundred, NumberWordKind.Dozen, NumberWordKind.Scale)

        /** Words after which a connecting word can stand. */
        val connectable = setOf(NumberWordKind.Hundred, NumberWordKind.Scale)

        /** Words that count parts, and words that can follow a connecting word. */
        val countable = setOf(NumberWordKind.Unit, NumberWordKind.Ten)
    }
}
