package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.language.NumberSuffix
import net.akazakov.unitcast.parser.core.language.NumberSyntax
import net.akazakov.unitcast.parser.core.language.NumberWord
import net.akazakov.unitcast.parser.core.language.NumberWordKind
import java.math.BigDecimal

private val units =
    listOf("zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine") +
        listOf("ten", "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen") +
        "nineteen"

/** Twenty is the first of them. */
private val tens = listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety")

private const val HUNDRED = 100L
private const val THOUSAND = 1_000L
private const val MILLION = 1_000_000L
private const val BILLION = 1_000_000_000L
private const val TRILLION = 1_000_000_000_000L

internal val englishNumberWords: List<NumberWord> =
    units.mapIndexed { index, text -> word(text, index.toLong(), NumberWordKind.Unit) } +
        tens.mapIndexed { index, text -> word(text, (index + 2) * 10L, NumberWordKind.Ten) } +
        listOf(
            word("hundred", HUNDRED, NumberWordKind.Hundred),
            word("dozen", 12, NumberWordKind.Dozen),
            word("thousand", THOUSAND, NumberWordKind.Scale),
            word("million", MILLION, NumberWordKind.Scale),
            word("billion", BILLION, NumberWordKind.Scale),
            word("trillion", TRILLION, NumberWordKind.Scale),
            word("half", 2, NumberWordKind.Fraction),
            word("halves", 2, NumberWordKind.Fraction),
            word("third", 3, NumberWordKind.Fraction),
            word("thirds", 3, NumberWordKind.Fraction),
            word("quarter", 4, NumberWordKind.Fraction),
            word("quarters", 4, NumberWordKind.Fraction),
        )

private fun word(text: String, value: Long, kind: NumberWordKind) = NumberWord(text, value.toBigDecimal(), kind)

/** Only `k` is clear on its own. The other letters are also units, so they need a unit before the number. */
internal val englishNumberSuffixes: List<NumberSuffix> =
    listOf(
        suffix("k", THOUSAND, needsUnitBefore = false),
        suffix("K", THOUSAND),
        suffix("M", MILLION),
        suffix("m", MILLION),
        suffix("B", BILLION),
        suffix("b", BILLION),
        suffix("bn", BILLION),
        suffix("T", TRILLION),
    )

private fun suffix(text: String, factor: Long, needsUnitBefore: Boolean = true) =
    NumberSuffix(text, BigDecimal.valueOf(factor), needsUnitBefore)

internal val englishNumberSyntax: NumberSyntax =
    NumberSyntax(exponentMarks = listOf('e', 'E'), radixPrefixes = mapOf('x' to 16, 'b' to 2, 'o' to 8))
