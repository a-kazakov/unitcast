package net.akazakov.unitcast.engine

import net.akazakov.unitcast.evaluator.ExactNumber
import java.math.BigInteger

internal const val PI = "π"

/** The signs of the roots by their degree. Those of a higher degree are hard to read. */
internal val rootSigns = mapOf(2 to "√", 3 to "∛", 4 to "∜")

/** A form with more products, a longer whole number or a higher power of pi is not short. */
private const val MOST_PRODUCTS = 2
private const val MOST_DIGITS = 3
internal const val LARGEST_POWER = 3

/**
 * A number as people write it without rounding: `√3/2`, `5/6`, `2√2`, `π/4`, `(1 + √5)/2`. Its digits are not in groups
 * and it has no decimal separator, so it is the same in all languages. The [symbols] are the whole numbers, constants
 * and signs of roots in it, in a fixed order.
 */
internal class ExactForm private constructor(val text: String, val symbols: List<String>) {
    companion object {
        /** `null` if the [number] is zero, or if its form is not short. */
        fun of(number: ExactNumber): ExactForm? {
            val products = number.terms.map(::Product)
                .sortedWith(compareBy({ it.isNegative }, { it.degree }, { it.powerOfPi }, { -it.radicand }))
            if (products.size !in 1..MOST_PRODUCTS || !products.all { it.isShort }) return null
            // The same divisor is written once, below the whole sum.
            val divisor = products.map { it.divisor }.distinct().singleOrNull()
            return if (divisor == null) {
                ExactForm(sumOf(products) { over(it.text, it.divisor) }, inOrder(products.flatMap { it.allSymbols }))
            } else {
                val sum = sumOf(products) { it.text }
                val symbols = products.flatMap { it.symbols } + divisor
                ExactForm(over(if (products.size > 1 && divisor != "1") "($sum)" else sum, divisor), inOrder(symbols))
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

        private fun over(text: String, divisor: String) = if (divisor == "1") text else "$text/$divisor"
    }
}

/** One [term] of a number. Its sign and its divisor are not in its own [text]. */
private class Product(private val term: ExactNumber.Term) {
    val degree: Int get() = term.degree
    val radicand: BigInteger get() = term.radicand
    val powerOfPi: Int get() = term.powerOfPi

    val isNegative: Boolean get() = term.size.sign < 0

    val divisor: String get() = "${term.size.denominator}"

    val isShort: Boolean
        get() = (degree == 1 || degree in rootSigns) && powerOfPi in 0..LARGEST_POWER &&
            listOf(term.size.numerator.abs(), term.size.denominator, radicand)
                .all { it.toString().length <= MOST_DIGITS }

    private val number: List<String> get() = listOf("${term.size.numerator.abs()}").filter { it != "1" }
    private val root: List<String>
        get() = if (degree == 1) emptyList() else listOf(rootSigns[degree].orEmpty(), "$radicand")

    val symbols: List<String> get() = number + List(maxOf(0, powerOfPi)) { PI } + root
    val allSymbols: List<String> get() = symbols + divisor

    val text: String
        get() {
            val pi = if (powerOfPi > 1) listOf(PI, superscript(powerOfPi)) else List(maxOf(0, powerOfPi)) { PI }
            return (number + pi + root).joinToString("").ifEmpty { "1" }
        }
}
