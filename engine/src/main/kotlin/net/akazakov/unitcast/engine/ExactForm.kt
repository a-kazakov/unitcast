package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.ExactNumber
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigInteger

internal const val PI = "π"
internal const val EULER = "e"

/** The signs of the roots by their degree. Those of a higher degree are hard to read. */
internal val rootSigns = mapOf(2 to "√", 3 to "∛", 4 to "∜")

/** A form with more products or a higher power of a constant is not short. */
private const val MOST_PRODUCTS = 2
internal const val LARGEST_POWER = 3

/** People read a form more easily than digits up to this size, which [sizeOf] measures. */
private val mostSize = Fraction.of(150)

/** A constant or a root is more informative than its digits, so a form with one is treated as that much smaller. */
private val symbolWorth = Fraction.of(4)

/**
 * A number as people write it without rounding: `√3/2`, `5/6`, `2√2`, `π/4`, `(1 + √5)/2`. Its digits are not grouped
 * and it has no decimal separator, so it is the same in all languages. The [symbols] are the whole numbers, constants
 * and signs of roots in it, in a fixed order.
 */
internal class ExactForm private constructor(val text: String, val symbols: List<String>) {
    companion object {
        /** `null` if the [number] is zero, or if its form is not short. */
        fun of(number: ExactNumber): ExactForm? {
            val products = number.terms.map(::Product)
                .sortedWith(compareBy({ it.isNegative }, { it.degree }, { it.power }, { -it.radicand }))
            val isShort = products.size in 1..MOST_PRODUCTS && products.all { it.isShort }
            return if (isShort && sizeOf(products) <= mostSize) written(products) else null
        }

        private fun written(products: List<Product>): ExactForm {
            // The same divisor is written once, below the whole sum.
            val divisor = products.map { it.divisor }.distinct().singleOrNull()
            return if (divisor == null) {
                ExactForm(sumOf(products) { over(it.text, it.divisor) }, inOrder(products.flatMap { it.allSymbols }))
            } else {
                val sum = sumOf(products) { it.text }
                val symbols = products.flatMap { it.symbols } + "$divisor"
                val isGrouped = products.size > 1 && divisor != BigInteger.ONE
                ExactForm(over(if (isGrouped) "($sum)" else sum, divisor), inOrder(symbols))
            }
        }

        /** The [symbols] in the order of a form. Nobody notices a one. */
        fun inOrder(symbols: List<String>): List<String> = symbols.filter { it != "1" }.sorted()

        private fun sumOf(products: List<Product>, text: (Product) -> String): String =
            products.withIndex().joinToString("") { (index, product) ->
                val sign = if (product.isNegative) "$MINUS" else "+"
                when {
                    index > 0 -> " $sign ${text(product)}"
                    product.isNegative -> sign + text(product)
                    else -> text(product)
                }
            }

        private fun over(text: String, divisor: BigInteger) = if (divisor == BigInteger.ONE) text else "$text/$divisor"
    }
}

/**
 * How hard the sum of the [products] is to read: the product of all whole numbers in it. A fraction above one is harder
 * the larger it is, because its digits already say how large, and 20/3 only says that it is six and something.
 */
private fun sizeOf(products: List<Product>): Fraction {
    val divisors = products.map { it.divisor }.distinct()
    val size = Fraction.of((products.flatMap { it.factors } + divisors).reduce(BigInteger::multiply), BigInteger.ONE)
    val fraction = products.singleOrNull()?.size ?: Fraction.One
    return when {
        products.any { it.hasSymbols } -> size / symbolWorth
        fraction > Fraction.One -> size * fraction
        else -> size
    }
}

/** One [term] of a number. Its sign and its divisor are not in its own [text]. */
private class Product(private val term: ExactNumber.Term) {
    /** Its constants and how often each of them is a factor. */
    private val constants = listOf(PI to term.powerOfPi, EULER to term.powerOfE).filter { it.second != 0 }

    val size: Fraction get() = term.size.absolute()
    val degree: Int get() = term.degree
    val radicand: BigInteger get() = term.radicand
    val power: Int get() = constants.sumOf { it.second }

    val isNegative: Boolean get() = term.size.sign < 0

    val divisor: BigInteger get() = size.denominator

    /** The whole numbers in the [text]. */
    val factors: List<BigInteger> get() = listOf(size.numerator, radicand)

    val hasSymbols: Boolean get() = degree > 1 || constants.isNotEmpty()

    val isShort: Boolean
        get() = (degree == 1 || degree in rootSigns) && constants.all { it.second in 1..LARGEST_POWER }

    private val number: List<String> get() = listOf("${size.numerator}").filter { it != "1" }
    private val root: List<String>
        get() = if (degree == 1) emptyList() else listOf(rootSigns.getValue(degree), "$radicand")

    val symbols: List<String> get() = number + constants.flatMap { (sign, power) -> List(power) { sign } } + root
    val allSymbols: List<String> get() = symbols + "$divisor"

    val text: String
        get() {
            val powers = constants.map { (sign, power) -> if (power > 1) sign + superscript(power) else sign }
            return (number + powers + root).joinToString("").ifEmpty { "1" }
        }
}
