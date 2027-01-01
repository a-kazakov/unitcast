package net.akazakov.unitcast.parser.core.tree

/** Roman numerals in their usual form, from 1 to 3999. */
public object RomanNumerals {
    /** The signs for 1, 5, 10, 50 and so on. */
    private const val SIGNS = "IVXLCDM"
    private const val FIVE = 5
    private val powers = listOf(1000, 100, 10, 1)

    /** The numbers that have such a form. */
    public val possible: IntRange = 1..3999

    private val numbers by lazy { possible.associateBy(::textOf) }

    /** The numeral for a [number], which has to be a [possible] one. */
    public fun textOf(number: Int): String {
        require(number in possible) { "no roman numeral for $number" }
        return powers.withIndex().joinToString("") { (index, power) ->
            digit(number / power % powers[2], SIGNS.drop(2 * (powers.lastIndex - index)))
        }
    }

    /** One decimal [digit], written with the first three of the [signs], which are worth one, five and ten of it. */
    private fun digit(digit: Int, signs: String): String {
        val isBeforeSign = digit % FIVE == FIVE - 1
        val ones = signs.take(1)
        return if (isBeforeSign) {
            ones + signs[digit / FIVE + 1]
        } else {
            signs.drop(1).take(digit / FIVE) + ones.repeat(digit % FIVE)
        }
    }

    /** The number of this [text], or `null` if it is not a numeral in capital letters. */
    public fun numberOf(text: String): Int? = if (text.all { it in SIGNS }) numbers[text] else null
}
