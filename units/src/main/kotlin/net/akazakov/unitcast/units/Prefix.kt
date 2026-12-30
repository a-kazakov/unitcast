package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Standing
import java.math.BigDecimal
import java.math.BigInteger

/** A [word] or [symbol] before the name of a unit that multiplies it by [factor]. */
internal data class Prefix(
    val word: String,
    val symbol: String,
    val factor: Fraction,
    /** `pa` is no petaampere, and `cc` no centicoulomb. */
    val standing: Standing = Standing.Usual,
    /** For a binary prefix, the symbol that people borrow from the decimal one, in upper case. */
    val decimalSymbol: String? = null,
)

private fun decimal(word: String, symbol: String, power: Int) =
    Prefix(word, symbol, Fraction.of(BigDecimal.ONE.scaleByPowerOfTen(power)))

private fun rare(word: String, symbol: String, power: Int) =
    Prefix(word, symbol, Fraction.of(BigDecimal.ONE.scaleByPowerOfTen(power)), Standing.Rare)

private fun binary(word: String, symbol: String, bits: Int) =
    Prefix(word, symbol, Fraction.of(BigInteger.ONE.shiftLeft(bits), BigInteger.ONE), decimalSymbol = symbol.take(1))

/** Prefixes from kilo up. */
private val bigPrefixes =
    listOf(
        rare("yotta", "Y", 24),
        rare("zetta", "Z", 21),
        rare("exa", "E", 18),
        rare("peta", "P", 15),
        decimal("tera", "T", 12),
        decimal("giga", "G", 9),
        decimal("mega", "M", 6),
        decimal("kilo", "k", 3),
    )

private val smallPrefixes =
    listOf(
        rare("hecto", "h", 2),
        rare("deca", "da", 1),
        rare("deci", "d", -1),
        rare("centi", "c", -2),
        decimal("milli", "m", -3),
        // The first symbol is the one that answers show, the second is for keyboards without it.
        decimal("micro", "µ", -6),
        decimal("micro", "u", -6),
        decimal("nano", "n", -9),
        decimal("pico", "p", -12),
        rare("femto", "f", -15),
        rare("atto", "a", -18),
        rare("zepto", "z", -21),
        rare("yocto", "y", -24),
    )

private val binaryPrefixes =
    listOf(
        binary("kibi", "Ki", 10),
        binary("mebi", "Mi", 20),
        binary("gibi", "Gi", 30),
        binary("tebi", "Ti", 40),
        binary("pebi", "Pi", 50),
        binary("exbi", "Ei", 60),
    )

internal val allPrefixes: List<Prefix> = bigPrefixes + smallPrefixes + binaryPrefixes

/** The prefixes that a unit with these [traits] takes. */
internal fun prefixesFor(traits: Set<String>): List<Prefix> = traits.flatMap { trait ->
    when (trait) {
        "si" -> bigPrefixes + smallPrefixes

        // Of data, there are petabytes too.
        "big" -> bigPrefixes.map { it.copy(standing = Standing.Usual) }

        "bin" -> binaryPrefixes

        else -> emptyList()
    }
}
