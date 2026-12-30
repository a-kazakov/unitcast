package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import java.math.BigDecimal
import java.math.BigInteger

/** A [word] or [symbol] before the name of a unit that multiplies it by [factor]. */
internal class Prefix(val word: String, val symbol: String, val factor: Fraction)

private fun decimal(word: String, symbol: String, power: Int) =
    Prefix(word, symbol, Fraction.of(BigDecimal.ONE.scaleByPowerOfTen(power)))

private fun binary(word: String, symbol: String, bits: Int) =
    Prefix(word, symbol, Fraction.of(BigInteger.ONE.shiftLeft(bits), BigInteger.ONE))

/** Prefixes from kilo up. */
private val bigPrefixes =
    listOf(
        decimal("yotta", "Y", 24),
        decimal("zetta", "Z", 21),
        decimal("exa", "E", 18),
        decimal("peta", "P", 15),
        decimal("tera", "T", 12),
        decimal("giga", "G", 9),
        decimal("mega", "M", 6),
        decimal("kilo", "k", 3),
    )

private val smallPrefixes =
    listOf(
        decimal("hecto", "h", 2),
        decimal("deca", "da", 1),
        decimal("deci", "d", -1),
        decimal("centi", "c", -2),
        decimal("milli", "m", -3),
        // The first symbol is the one that answers show, the second is for keyboards without it.
        decimal("micro", "µ", -6),
        decimal("micro", "u", -6),
        decimal("nano", "n", -9),
        decimal("pico", "p", -12),
        decimal("femto", "f", -15),
        decimal("atto", "a", -18),
        decimal("zepto", "z", -21),
        decimal("yocto", "y", -24),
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
        "big" -> bigPrefixes
        "bin" -> binaryPrefixes
        else -> emptyList()
    }
}
