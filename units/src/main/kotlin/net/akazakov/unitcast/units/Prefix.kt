package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Standing
import java.math.BigDecimal
import java.math.BigInteger

/** What multiplies a unit by [factor]. The id of the whole unit begins with that of the prefix. */
public data class Prefix(
    public val id: String,
    public val factor: Fraction,
    /** `pa` is no petaampere, and `cc` no centicoulomb. */
    public val standing: Standing = Standing.Usual,
)

private fun decimal(id: String, power: Int) = Prefix(id, Fraction.of(BigDecimal.ONE.scaleByPowerOfTen(power)))

private fun rare(id: String, power: Int) =
    Prefix(id, Fraction.of(BigDecimal.ONE.scaleByPowerOfTen(power)), Standing.Rare)

private fun binary(id: String, bits: Int) = Prefix(id, Fraction.of(BigInteger.ONE.shiftLeft(bits), BigInteger.ONE))

/** Prefixes from kilo up. */
private val bigPrefixes =
    listOf(
        rare("yotta", 24),
        rare("zetta", 21),
        rare("exa", 18),
        rare("peta", 15),
        decimal("tera", 12),
        decimal("giga", 9),
        decimal("mega", 6),
        decimal("kilo", 3),
    )

private val smallPrefixes =
    listOf(
        rare("hecto", 2),
        rare("deca", 1),
        rare("deci", -1),
        rare("centi", -2),
        decimal("milli", -3),
        decimal("micro", -6),
        decimal("nano", -9),
        decimal("pico", -12),
        rare("femto", -15),
        rare("atto", -18),
        rare("zepto", -21),
        rare("yocto", -24),
    )

private val binaryPrefixes =
    listOf(
        binary("kibi", 10),
        binary("mebi", 20),
        binary("gibi", 30),
        binary("tebi", 40),
        binary("pebi", 50),
        binary("exbi", 60),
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
