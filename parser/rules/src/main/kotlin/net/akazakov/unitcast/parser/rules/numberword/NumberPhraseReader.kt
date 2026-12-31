package net.akazakov.unitcast.parser.rules.numberword

import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import net.akazakov.unitcast.parser.core.language.WordRole
import net.akazakov.unitcast.parser.core.rule.LiteralMatch
import net.akazakov.unitcast.parser.core.rule.LiteralScope
import net.akazakov.unitcast.parser.core.rule.Operand
import net.akazakov.unitcast.parser.core.rule.Outcome
import net.akazakov.unitcast.parser.core.rule.WordMatch
import net.akazakov.unitcast.parser.core.token.Token
import java.math.BigDecimal

/** Reads the longest number in words at the start of a [scope]. Nothing continues it at the token [limit] or later. */
internal class NumberPhraseReader(private val scope: LiteralScope, private val limit: Int = Int.MAX_VALUE) {
    private val start = scope.start
    private val algebra = scope.context.algebra

    fun read(): LiteralMatch? {
        val article = scope.roleAt(start, NumberWordRule.article)
        val first = article?.end ?: start
        val word = scope.numberWordAt(first)
        return when {
            word == null -> scope.multipliedAt(start)?.let(::readDigits)
            word.value.kind == NumberWordKind.Fraction -> readPart(word, hasArticle = article != null)
            article != null && word.value.kind !in multiples -> null
            else -> readCardinal(first, Cardinal().apply { if (article != null) startWithOne() })
        }
    }

    /**
     * Digits and then words that multiply them, possibly several times with smaller and smaller words. The rest of the
     * number may be in words.
     */
    private fun readDigits(first: Multiplied): LiteralMatch? {
        var last = first
        var value = last.value
        while (last.multiple != null) {
            // Digits before a percent sign begin a percentage of the number.
            val next = scope.multipliedAt(last.end)
                ?.takeIf { it.value < last.smallest && scope.roleAt(it.end, percent) == null } ?: break
            value += next.value * last.unitAfter(next)
            last = next
        }
        // An article begins the next phrase.
        val multiple = last.multiple.takeIf { scope.roleAt(last.end, NumberWordRule.article) == null }
        return when (multiple) {
            null -> readSum(value, last.end, last.one).takeIf { it.end > start + 1 }
            else -> readCardinal(last.end, Cardinal().apply { startWith(value, multiple) }, last)
        }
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
            number.then { algebra.multiply(it, number(multiple.value.value, end, multiple.end)) },
        )
    }

    /** Goes on with the [cardinal] at [first], after digits and the words [before]. */
    private fun readCardinal(first: Int, cardinal: Cardinal, before: Multiplied? = null): LiteralMatch {
        var end = first
        var next = wordAfter(first, cardinal)
        // What a part following the number is a fraction of.
        var one = before?.one ?: BigDecimal.ONE
        // One of ten parts of the last word, if a digit directly after it counts them.
        var tenth = one.movePointLeft(1).takeIf { before != null && before.decimals > 0 }
        var decimals = BigDecimal.ZERO
        while (next != null && cardinal.accept(next.value)) {
            val isDigit = next.value.value < BigDecimal.TEN && scope.numberWordAt(end)?.end == next.end
            decimals = if (tenth != null && isDigit) next.value.value * (tenth - BigDecimal.ONE) else BigDecimal.ZERO
            val decimalsAfter = scope.decimalsAfter(end, next.end)
            one = next.value.partsOf(decimalsAfter)
            tenth = one.movePointLeft(1).takeIf { decimalsAfter > 0 }
            end = next.end
            next = wordAfter(end, cardinal)
        }
        val value = cardinal.value + decimals
        // Three and a word that means both a half and "and a half" are most likely three and a half.
        val part = next?.takeIf { it.value.kind == NumberWordKind.Fraction && cardinal.last in countable }
            ?.takeIf { scope.roleAt(end, NumberWordRule.andHalf) == null }
        return when {
            part != null -> multiplied(part.end, partOf(cardinal.value, part.value, start, part.end))
            else -> readDecimals(value, end) ?: readSum(value, end, one)
        }
    }

    /** The number word at [index], or the one after a hyphen or after a word that only connects. */
    private fun wordAfter(index: Int, cardinal: Cardinal): WordMatch<NumberWord>? {
        val hyphen = scope.token(index)
        val isHyphen = index > start && hyphen is Token.Symbol && hyphen.text == "-" && !hyphen.spaceBefore
        val connector = scope.roleAt(index, NumberWordRule.and)?.takeIf { cardinal.last in connectable }
        val position = when {
            isHyphen && !scope.token(index + 1).spaceBefore -> index + 1
            connector != null && !isPartAt(connector.end) -> connector.end
            else -> index
        }
        return if (position < limit) scope.numberWordAt(position) else null
    }

    /** Whether a part starts at [index], perhaps with an article, which may also be the word for one. */
    private fun isPartAt(index: Int): Boolean = listOfNotNull(index, scope.roleAt(index, NumberWordRule.article)?.end)
        .any { scope.numberWordAt(it)?.value?.kind == NumberWordKind.Fraction }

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

    /**
     * The number itself, or the sum of it and a part of [one]: two and a half. After a multiple such as a million, or
     * one that digits after it can divide, it is a part of that one.
     */
    private fun readSum(whole: BigDecimal, end: Int, one: BigDecimal): LiteralMatch {
        val number = number(whole, start, end)
        val half = scope.roleAt(end, NumberWordRule.andHalf)
        if (half != null) {
            val next = scope.multipleAt(half.end)
            val multiple = next?.value?.value ?: BigDecimal.ONE
            // A number such as a million before two hundred and a half thousand has a multiple already.
            val multiplied = if (one > BigDecimal.ONE && next != null) whole % multiple else whole
            val value = whole - multiplied + (multiplied + oneHalf * one) * multiple
            val halfEnd = next?.end ?: half.end
            return LiteralMatch(halfEnd, Outcome.Accepted(number(value, start, halfEnd)))
        }
        val and = scope.roleAt(end, NumberWordRule.and)
        val article = and?.let { scope.roleAt(it.end, NumberWordRule.article) }
        val index = article?.end ?: and?.end
        val part = index?.let { scope.numberWordAt(it) }?.takeIf { it.value.kind == NumberWordKind.Fraction }
        return if (part == null) {
            LiteralMatch(end, Outcome.Accepted(number))
        } else {
            val outcome = partOf(one, part.value, index, part.end).then { algebra.add(number, it) }
            multiplied(part.end, outcome)
        }
    }

    private fun partOf(count: BigDecimal, part: NumberWord, start: Int, end: Int): Outcome =
        algebra.divide(number(count, start, end), number(part.value, start, end))

    private fun number(value: BigDecimal, start: Int, end: Int): Operand = Operand.number(value, scope.span(start, end))

    private companion object {
        val oneHalf = BigDecimal("0.5")
        val percent = WordRole("percent")

        /** Words after which a connecting word can come. */
        val connectable =
            scales + setOf(NumberWordKind.Hundred, NumberWordKind.Hundreds)

        /** Words that count parts. */
        val countable = setOf(NumberWordKind.Unit, NumberWordKind.Ten)
    }
}

private val hundred = BigDecimal(100)
private val scales = setOf(NumberWordKind.Scale, NumberWordKind.Myriad)

/** What a part after this word is a fraction of, and so are digits that can be its [decimals]. */
private fun NumberWord.partsOf(decimals: Int): BigDecimal = when {
    // Three hundred in one word are still hundreds.
    kind == NumberWordKind.Hundreds && decimals > 0 -> hundred

    kind in scales || kind == NumberWordKind.Dozen || decimals > 0 -> value

    else -> BigDecimal.ONE
}

/** Digits and the words after them. */
private class Multiplied(
    val end: Int,
    val value: BigDecimal,
    /** How many digits the number before the words has. */
    private val digits: Int,
    /** The last word, if there is one. */
    val multiple: NumberWord?,
    /** How many digits after the last word can be decimals of it. */
    val decimals: Int,
) {
    /** What the last word multiplies by. */
    val smallest: BigDecimal = multiple?.value ?: BigDecimal.ONE

    /** What a part following the number is a fraction of. */
    val one: BigDecimal = multiple?.partsOf(decimals) ?: BigDecimal.ONE

    /** What the digits [next] after this count. */
    fun unitAfter(next: Multiplied): BigDecimal {
        val areDecimals = next.digits <= decimals && next.multiple == null
        return if (areDecimals) smallest.movePointLeft(next.digits) else BigDecimal.ONE
    }
}

/** Digits at [index] and the words after them that multiply them: larger and larger ones, and a dozen. */
private fun LiteralScope.multipliedAt(index: Int): Multiplied? {
    val number = token(index) as? Token.Number ?: return null
    val digits = number.digits.length
    var match = Multiplied(index + 1, number.value, digits, multiple = null, decimals = 0)
    while (true) {
        val multiple = multipleAt(match.end)
            ?.takeIf { it.value.kind == NumberWordKind.Dozen || it.value.value > match.smallest } ?: break
        val decimals = decimalsAfter(match.end, multiple.end)
        match = Multiplied(multiple.end, match.value * multiple.value.value, digits, multiple.value, decimals)
    }
    return match
}

/** Words that can follow digits or an article. */
private val multiples =
    setOf(NumberWordKind.Hundred, NumberWordKind.Dozen, NumberWordKind.Scale, NumberWordKind.Myriad)

/** How many digits after the number word from [index] to [end] can be decimals of the multiple at its end. */
private fun LiteralScope.decimalsAfter(index: Int, end: Int): Int =
    (index..<end).firstNotNullOfOrNull { roleAt(it, NumberWordRule.decimalsAfter)?.takeIf { word -> word.end == end } }
        ?.value ?: 0

private fun LiteralScope.multipleAt(index: Int): WordMatch<NumberWord>? =
    numberWordAt(index)?.takeIf { it.value.kind in multiples }
        // The word may only be the beginning of the name of a unit. Digits after it can be more than an exponent.
        ?.takeIf { word -> decimalsAfter(index, word.end) > 0 || unitNamesAt(index).none { it.end > word.end } }
