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
    private val start = scope.start
    private val algebra = scope.context.algebra

    fun read(): LiteralMatch? {
        val article = scope.roleAt(start, NumberWordRule.article)
        val first = article?.end ?: start
        val word = scope.numberWordAt(first)
        return when {
            word == null -> readDigits()
            word.value.kind == NumberWordKind.Fraction -> readPart(word, hasArticle = article != null)
            article != null && word.value.kind !in multiples -> null
            else -> readCardinal(first, startsWithOne = article != null)
        }
    }

    /** Digits and then words that multiply them, possibly several times with smaller and smaller words. */
    private fun readDigits(): LiteralMatch? {
        var last = readMultiplied(start) ?: return null
        var value = last.value
        while (last.smallest > BigDecimal.ONE) {
            val next = readMultiplied(last.end)?.takeIf { it.value < last.smallest } ?: break
            value += next.value
            last = next
        }
        return readSum(value, last.end).takeIf { it.end > start + 1 }
    }

    private class Multiplied(
        val end: Int,
        val value: BigDecimal,
        /** What the last word multiplies by, or one if there is no such word. */
        val smallest: BigDecimal,
    )

    /** Digits at [index] and the words after them that multiply them. */
    private fun readMultiplied(index: Int): Multiplied? {
        var match = (scope.token(index) as? Token.Number)?.let { Multiplied(index + 1, it.value, BigDecimal.ONE) }
        while (match != null) {
            val multiple = scope.multipleAt(match.end) ?: break
            match = Multiplied(multiple.end, match.value * multiple.value, multiple.value)
        }
        return match
    }

    /** One part, such as a half. An article between it and a unit or a multiple is part of it. */
    private fun readPart(word: WordMatch<NumberWord>, hasArticle: Boolean): LiteralMatch {
        val article = scope.roleAt(word.end, NumberWordRule.article)?.takeIf { !hasArticle }
        val isBeforeMore = article != null &&
            (scope.unitNamesAt(article.end).isNotEmpty() || scope.multipleAt(article.end) != null)
        val end = if (isBeforeMore) article.end else word.end
        return multiplied(end, partOf(BigDecimal.ONE, word.value, start, end))
    }

    /** The [number] up to the token [end] times the word after it, if that is a multiple. */
    private fun multiplied(end: Int, number: Outcome): LiteralMatch {
        val multiple = scope.multipleAt(end) ?: return LiteralMatch(end, number)
        return LiteralMatch(
            multiple.end,
            number.then { algebra.multiply(it, number(multiple.value, end, multiple.end)) },
        )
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
            part != null -> multiplied(part.end, partOf(cardinal.value, part.value, start, part.end))
            else -> readDecimals(cardinal.value, end) ?: readSum(cardinal.value, end)
        }
    }

    /** The number word at [index], or the one after a hyphen or after a word that only connects. */
    private fun wordAfter(index: Int, cardinal: Cardinal): WordMatch<NumberWord>? {
        val hyphen = scope.token(index)
        val isHyphen = index > start && hyphen is Token.Symbol && hyphen.text == "-" && !hyphen.spaceBefore
        val connector = scope.roleAt(index, NumberWordRule.and)?.takeIf { cardinal.last in connectable }
        val position = when {
            isHyphen && !scope.token(index + 1).spaceBefore -> index + 1
            connector != null && scope.numberWordAt(connector.end)?.value?.kind in countable -> connector.end
            else -> index
        }
        return scope.numberWordAt(position)
    }

    /** Digits in words after a decimal mark. */
    private fun readDecimals(whole: BigDecimal, index: Int): LiteralMatch? {
        val mark = scope.roleAt(index, NumberWordRule.decimalMark) ?: return null
        var end = mark.end
        var value = whole
        var place = BigDecimal.ONE
        while (true) {
            val digit = scope.numberWordAt(end)
                ?.takeIf { it.value.kind == NumberWordKind.Unit && it.value.value < BigDecimal.TEN } ?: break
            place = place.movePointLeft(1)
            value += place * digit.value.value
            end = digit.end
        }
        return if (end == mark.end) null else LiteralMatch(end, Outcome.Accepted(number(value, start, end)))
    }

    /** The number itself, or the sum of it and one part: two and a half. */
    private fun readSum(whole: BigDecimal, end: Int): LiteralMatch {
        val number = number(whole, start, end)
        val half = scope.roleAt(end, NumberWordRule.andHalf)
        if (half != null) {
            return LiteralMatch(half.end, Outcome.Accepted(number(whole + oneHalf, start, half.end)))
        }
        val and = scope.roleAt(end, NumberWordRule.and)
        val article = and?.let { scope.roleAt(it.end, NumberWordRule.article) }
        val index = article?.end ?: and?.end
        val part = index?.let { scope.numberWordAt(it) }?.takeIf { it.value.kind == NumberWordKind.Fraction }
        return if (part == null) {
            LiteralMatch(end, Outcome.Accepted(number))
        } else {
            val outcome = partOf(BigDecimal.ONE, part.value, index, part.end).then { algebra.add(number, it) }
            multiplied(part.end, outcome)
        }
    }

    private fun partOf(count: BigDecimal, part: NumberWord, start: Int, end: Int): Outcome =
        algebra.divide(number(count, start, end), number(part.value, start, end))

    private fun number(value: BigDecimal, start: Int, end: Int): Operand = Operand.number(value, scope.span(start, end))

    private companion object {
        val oneHalf = BigDecimal("0.5")

        /** Words after which a connecting word can come. */
        val connectable =
            setOf(NumberWordKind.Hundred, NumberWordKind.Hundreds, NumberWordKind.Scale, NumberWordKind.Myriad)

        /** Words that count parts, and words that can follow a connecting word. */
        val countable = setOf(NumberWordKind.Unit, NumberWordKind.Ten)
    }
}

/** Words that can follow digits or an article. */
private val multiples =
    setOf(NumberWordKind.Hundred, NumberWordKind.Dozen, NumberWordKind.Scale, NumberWordKind.Myriad)

private fun LiteralScope.multipleAt(index: Int): WordMatch<BigDecimal>? =
    numberWordAt(index)?.takeIf { it.value.kind in multiples }?.let { WordMatch(it.end, it.value.value) }
        // The word may only be the beginning of the name of a unit.
        ?.takeIf { word -> unitNamesAt(index).none { it.end > word.end } }
