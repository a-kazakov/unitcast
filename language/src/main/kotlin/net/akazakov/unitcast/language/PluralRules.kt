package net.akazakov.unitcast.language

import java.math.BigDecimal

/** The form that a word has after a number, with the rules and the names of the categories from CLDR. */
internal class PluralRules(rules: Map<String, String>) {
    private val rules: List<Pair<String, List<List<Relation>>>> = rules.map { (category, rule) ->
        category to rule.split(" or ").map { part -> part.split(" and ").map(::Relation) }
    }

    /** The category of a [number] as answers write it, without zeros at the end. */
    fun categoryOf(number: BigDecimal): String {
        val shown = number.abs().stripTrailingZeros().let { if (it.scale() < 0) it.setScale(0) else it }
        return rules.firstOrNull { (_, parts) -> parts.any { part -> part.all { it.holds(shown) } } }?.first ?: OTHER
    }

    /** One condition, such as `n % 10 = 2..4,7` or `v != 0`. */
    private class Relation(text: String) {
        private val words = text.trim().split(" ")
        private val operand = words[0]
        private val modulus = if (words[1] == "%") words[2].toBigDecimal() else null
        private val isEqual = words[words.size - 2] == "="
        private val ranges = words.last().split(",").map { range ->
            range.substringBefore("..").toBigDecimal() to range.substringAfter("..").toBigDecimal()
        }

        fun holds(number: BigDecimal): Boolean {
            val decimals = maxOf(number.scale(), 0)
            val value = when (operand) {
                "n" -> number

                "i" -> number.toBigInteger().toBigDecimal()

                "v", "w" -> decimals.toBigDecimal()

                "f", "t" -> number.remainder(BigDecimal.ONE).movePointRight(decimals)

                // The exponent of a compact number. None is shown.
                else -> BigDecimal.ZERO
            }
            val rest = if (modulus == null) value else value.remainder(modulus)
            val isInside = ranges.any { (from, to) ->
                rest.compareTo(from) == 0 || (rest > from && rest <= to && rest.stripTrailingZeros().scale() <= 0)
            }
            return isInside == isEqual
        }
    }

    companion object {
        const val OTHER = "other"
    }
}
