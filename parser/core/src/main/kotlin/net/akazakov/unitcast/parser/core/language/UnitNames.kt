package net.akazakov.unitcast.parser.core.language

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import java.math.BigDecimal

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
    val lengthText = length?.let { "${it.number.toPlainString()} ${nameOf(it.unit, UnitPlace.After(it.number))}" }
    return when {
        unit != unit.single -> "${unit.count} ${textOf(unit.single, UnitPlace.After(unit.count.toBigDecimal()))}"
        length == null -> nameOf(unit, place)
        length.isWholeName -> checkNotNull(lengthText)
        else -> "${nameOf(unit, place)} ($lengthText)"
    }
}
