package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.language.UnitPlace
import java.math.BigDecimal

/**
 * The forms of one name, written as `one=mile;miles`. The part without a category is the usual one. The others are for
 * the numbers of that category, or `alone` for a unit without a number.
 */
internal class NameForms(text: String) {
    private val byPlace: Map<String, String> = text.split(";").associate {
        if ('=' in it) it.substringBefore('=') to it.substringAfter('=') else PluralRules.OTHER to it
    }

    /** Every form once, in the order of the file. */
    val all: Set<String> = byPlace.values.toSet()

    /** The form for most amounts. */
    val usual: String get() = byPlace[PluralRules.OTHER] ?: all.last()

    fun at(place: UnitPlace, rules: PluralRules): String {
        val name = when (place) {
            is UnitPlace.After -> byPlace[rules.categoryOf(place.number ?: many)]
            UnitPlace.Each -> byPlace[EACH] ?: byPlace[rules.categoryOf(BigDecimal.ONE)]
            UnitPlace.Alone -> byPlace[ALONE]
        }
        return name ?: usual
    }

    private companion object {
        const val EACH = "each"
        const val ALONE = "alone"

        /** What nobody has calculated yet reads best as a large number. */
        val many: BigDecimal = BigDecimal(100)
    }
}
