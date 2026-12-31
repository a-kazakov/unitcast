package net.akazakov.unitcast.parser.core.token

import net.akazakov.unitcast.parser.core.language.WordRole

/** The words with one of these [roles] or an operator, which stand between two values. */
internal class Relations(private val roles: Set<WordRole>) {
    /**
     * What is left of a [use] behind the meanings of the word in the [earlier] languages. A word between two values
     * gives way to its other roles there, and after digits also to a unit; a number gives way after digits to both a
     * unit and the short form of a large number. The short name of a day or a month gives way to the words of all
     * [other] languages.
     */
    fun behind(use: WordUse, earlier: List<Meaning>, other: List<Meaning>): RankedUse? {
        val isUnit = earlier.any { it.units.isNotEmpty() }
        return when (use) {
            is WordUse.Role if use.role in roles -> {
                val known = earlier.flatMap { it.roles }.filter { it in roles }
                RankedUse(use, isUnit).takeIf { known.isEmpty() || use.role in known }
            }

            is WordUse.Operator -> RankedUse(use, isUnit).takeIf { earlier.all { it.roles.isEmpty() } }

            is WordUse.Number -> RankedUse(use, isUnit || earlier.any { it.suffix != null })

            is WordUse.Month, is WordUse.Weekday -> RankedUse(use).takeIf {
                other.all { it.roles.isEmpty() }
            }

            else -> RankedUse(use)
        }
    }

    /** Whether a word with this [meaning] is one of them, and no unit. */
    fun hold(meaning: Meaning): Boolean = meaning.units.isEmpty() &&
        meaning.uses.any { it is WordUse.Operator || (it is WordUse.Role && it.role in roles) }
}
