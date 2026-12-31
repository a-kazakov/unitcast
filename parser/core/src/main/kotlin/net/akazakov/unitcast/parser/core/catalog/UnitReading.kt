package net.akazakov.unitcast.parser.core.catalog

import java.math.BigDecimal

/** One meaning of an ambiguous word. */
public sealed interface Reading

/**
 * What a word that does not denote a unit means in one language: a number, an operation, or roles in the grammar. A word with the
 * same meaning in two languages has one reading. The [id] can be stored.
 */
public data class WordReading(val id: String) : Reading

/** The place whose full [name] the parsed line shows, for a name that several places have. */
public data class ZoneReading(val name: String) : Reading

/** One meaning of a spelling: a product of powers of units, taken [count] times. */
public data class UnitReading(
    val factors: List<TemplateFactor>,
    /**
     * A number that is part of the word, like `dozen`, and that the parsed line writes out. It is a written
     * number, not a conversion factor.
     */
    val count: BigDecimal = BigDecimal.ONE,
) : Reading {
    init {
        require(factors.isNotEmpty()) { "a reading needs a unit" }
    }

    public constructor(unit: CatalogUnit) : this(listOf(TemplateFactor(unit, 1)))
}

/** A power of a [unit] in a [UnitReading]. */
public data class TemplateFactor(val unit: CatalogUnit, val exponent: Int) {
    init {
        require(exponent != 0) { "$unit has the exponent zero" }
    }
}

/** A way to write a [reading]. */
public class UnitSpelling(
    public val text: String,
    public val reading: UnitReading,
    /** `true` if another mix of upper and lower case usually means something else. */
    public val caseSensitive: Boolean = false,
    /** `true` if the word may come directly before its number. */
    public val writtenBefore: Boolean = false,
    /** Regions where this spelling comes before the others. An empty set means no preference. */
    public val regions: Set<String> = emptySet(),
    /**
     * `false` if the word may only come before its number. A word that may appear on both sides is not a unit between
     * two numbers. To allow that, add one spelling for each side.
     */
    public val writtenAfter: Boolean = true,
    public val standing: Standing = Standing.Usual,
    /** `true` if the word only has this meaning in a sum with a quantity of the same dimension, or as its target. */
    public val isPart: Boolean = false,
    /** `true` if the parsed line writes the unit like this. */
    public val isName: Boolean = false,
    /** The code of the language that has this spelling, or `null` if every language has it. */
    public val language: String? = null,
    /** `true` if a language that comes first has the same letters for a unit or a large number, whatever their case. */
    internal val isLater: Boolean = false,
    public val singular: Singular? = null,
) {
    /** The same spelling with another [reading], of which it is not the one name. */
    public fun meaning(reading: UnitReading): UnitSpelling = copy(reading, isName = false, isLater)

    /** The same spelling behind those of a language that comes first. */
    internal fun asLater(): UnitSpelling = copy(reading, isName, isLater = true)

    private fun copy(reading: UnitReading, isName: Boolean, isLater: Boolean) = UnitSpelling(
        text,
        reading,
        caseSensitive,
        writtenBefore,
        regions,
        writtenAfter,
        standing,
        isPart,
        isName,
        language,
        isLater,
        singular,
    )

    /** A form for one of the unit, in languages in which one word asks how many and how much. */
    public enum class Singular {
        /** Nobody counts it: how much is one of it. */
        Asked,

        /** Whatever precedes it is counted, whatever its form is: how many are in one of it. */
        Whole,
    }

    /** How much a spelling counts against other meanings of the same letters. */
    public enum class Standing {
        Usual,

        /** Ranks behind the usual spellings in exactly the same case, whatever the user prefers. */
        Second,

        /** Nobody expects this meaning from a word in another case, unless it has no other. */
        Rare,
    }
}
