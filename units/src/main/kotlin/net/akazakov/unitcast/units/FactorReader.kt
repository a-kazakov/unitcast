package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigDecimal

/** The factor of a currency that has a rate of its own. */
internal const val RATE = "rate"

private const val SHIFT = '+'

/** Works out the factors of units, which may refer to each other in any order. */
internal class FactorReader(private val formulaOf: (id: String) -> String) {
    private val sizes = mutableMapOf<String, Size>()

    /** The size of the unit [id] with a [prefix]. */
    fun scaleOf(id: String, prefix: Fraction): Scale {
        val size = sizeOf(id)
        val shift = formulaOf(id).substringAfter(SHIFT, "").ifEmpty { null }?.let { Fraction.of(BigDecimal(it)) }
        val zero = if (shift == null) Fraction.Zero else shift / prefix
        return Scale(size.factor * prefix, size.powerOfPi, zero, size.currency)
    }

    private fun sizeOf(id: String): Size = sizes[id] ?: read(id).also { sizes[id] = it }

    private fun read(id: String): Size {
        val formula = formulaOf(id).substringBefore(SHIFT)
        return if (formula == RATE) Size(Fraction.One, currency = id) else product(formula)
    }

    private fun product(formula: String): Size = step.findAll(formula).fold(Size(Fraction.One)) { size, match ->
        val (operator, term) = match.destructured
        val next = termOf(term)
        val isDivided = operator == "/"
        Size(
            if (isDivided) size.factor / next.factor else size.factor * next.factor,
            size.powerOfPi + if (isDivided) -next.powerOfPi else next.powerOfPi,
            size.currency ?: next.currency,
        )
    }

    private fun termOf(term: String): Size {
        val number = term.toBigDecimalOrNull()
        return when {
            number != null -> Size(Fraction.of(number))
            term == "pi" -> Size(Fraction.One, powerOfPi = 1)
            else -> sizeOf(term)
        }
    }

    private class Size(val factor: Fraction, val powerOfPi: Int = 0, val currency: String? = null)

    private companion object {
        val step = Regex("([*/]?)([^*/]+)")
    }
}
