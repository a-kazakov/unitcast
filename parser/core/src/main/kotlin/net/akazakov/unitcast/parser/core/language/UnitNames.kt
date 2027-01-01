package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.catalog.StatedLength
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext

/** The names of units in one language. */
public fun interface UnitNames {
    /** How the parsed line writes this unit. Neither its count nor its stated length matters. */
    public fun nameOf(unit: CatalogUnit, place: UnitPlace): String
}

/** Where a unit stands, which decides about the form of its name. */
public sealed interface UnitPlace {
    /** After a [number], or after something else that has a value, if it is `null`. */
    public class After(public val number: BigDecimal?) : UnitPlace

    /** After a slash or before a multiplied unit, where it is one of them. */
    public data object Each : UnitPlace

    /** Without a number, as the form of an answer. */
    public data object Alone : UnitPlace
}

/** The whole name of a [unit], with the count and the length that belong to it. */
public fun UnitNames.textOf(unit: CatalogUnit, place: UnitPlace): String {
    val length = unit.statedLength
    return when {
        unit != unit.single -> "${unit.count} ${textOf(unit.single, UnitPlace.After(unit.count.toBigDecimal()))}"
        length == null -> nameOf(unit, place)
        length.isWholeName -> textOf(length)
        else -> "${nameOf(unit, place)} (${textOf(length)})"
    }
}

/** The [length] as it can be typed: `12 bloops`, `12.25 bloops`, or `146.25/12 bloops` if it is a twelfth. */
public fun UnitNames.textOf(length: StatedLength): String {
    val number = length.number
    val place = UnitPlace.After(number.numerator.toBigDecimal().divide(number.denominator.toBigDecimal(), rounded))
    val dividend = checkNotNull((number * Fraction.of(length.divisor, BigInteger.ONE)).toDecimalOrNull())
    val divisor = if (length.isQuotient) "/${length.divisor}" else ""
    return "${dividend.toPlainString()}$divisor ${nameOf(length.unit, place)}"
}

/** Enough digits to decide about the form of a name. */
private val rounded = MathContext(10)
