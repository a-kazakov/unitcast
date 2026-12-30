package net.akazakov.unitcast.parser.core.rule

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import net.akazakov.unitcast.parser.core.catalog.RateShape
import net.akazakov.unitcast.parser.core.tree.UnitExpression

/** Written numerators and denominators are only listed up to this number. */
private const val MAX_WRITTEN_DIMENSIONS = 8

/** What is known about a value without calculating it. Readings with equal types are interchangeable. */
public class ValueType internal constructor(
    public val kind: Kind,
    public val dimension: Dimension,
    /**
     * The dimensions that the text multiplies, in a fixed order. A dimension that also stands in the
     * [denominators] of the same written rate is not cancelled.
     */
    public val numerators: List<Dimension> = emptyList(),
    /** The dimensions that the text divides by, in a fixed order. */
    public val denominators: List<Dimension> = emptyList(),
    /** The quotient that a single unit implies although it is not written as one. */
    public val impliedRate: RateShape? = null,
    /** Whether this is a point on a scale whose zero is arbitrary. It has no multiples and no powers. */
    internal val hasArbitraryZero: Boolean = false,
) {
    private val hash = listOf(kind, dimension, numerators, denominators).hashCode()

    /** Whether this is a point in time and not an amount. */
    public val isMoment: Boolean get() = kind == Kind.Day || kind == Kind.TimeOfDay || kind == Kind.Moment

    /** Whether this is a number without a unit, possibly a number of hundredths. */
    public val isPlain: Boolean get() = kind == Kind.Number || kind == Kind.Percent

    /** Whether this is an angle that can become a number, see [OpenAngles]. */
    internal val isAngle: Boolean get() = kind == Kind.Angle

    /** Whether this is an amount that can be calculated with. */
    internal val isAmount: Boolean get() = !isMoment && !isPart

    /** Whether this needs a quantity of its dimension to be added to. */
    internal val isPart: Boolean get() = kind == Kind.Part

    /** Whether a unit that needs a quantity next to it has one in this: an amount of one dimension that does not express a rate. */
    internal val takesParts: Boolean
        get() = isPart || isAngle || (kind == Kind.Quantity && !dimensionIsRate)

    private val dimensionIsRate: Boolean get() = denominators.isNotEmpty() || numerators != listOf(dimension)

    /** Whether this is the type of a single unit of angles. */
    internal val isAngular: Boolean get() = this == quantity(Dimension.None)

    /** Whether this is a number that the text writes as a quotient of two quantities of one dimension. */
    internal val isRatio: Boolean get() = isPlain && denominators.isNotEmpty()

    /** Whether this is a quotient in which the units cancel, so a number or one base dimension is left. */
    internal val isNoRate: Boolean get() = isRatio || (dimension.isBase && dimension !in numerators)

    /** The same rate as a unit, such as one of a dimension for each other one of it. */
    internal fun asQuantity(): ValueType = ValueType(Kind.Quantity, dimension, numerators, denominators, impliedRate)

    /** The type of the same amount if its unit has a meaning only next to a quantity. */
    internal fun asPart(): ValueType = ValueType(Kind.Part, dimension, numerators, denominators, impliedRate)

    override fun hashCode(): Int = hash

    override fun equals(other: Any?): Boolean = this === other ||
        (other is ValueType && hash == other.hash && hasSameAmountAs(other) && hasSameRateAs(other))

    private fun hasSameAmountAs(other: ValueType): Boolean =
        kind == other.kind && dimension == other.dimension && hasArbitraryZero == other.hasArbitraryZero

    private fun hasSameRateAs(other: ValueType): Boolean =
        numerators == other.numerators && denominators == other.denominators && impliedRate == other.impliedRate

    override fun toString(): String = "$kind $numerators / $denominators"

    public enum class Kind {
        Number,
        Percent,

        /** An angle of a function or a conversion, which becomes a number where the formula needs one. */
        Angle,
        Quantity,

        /** A quantity whose unit is understood only in a sum with another one. */
        Part,
        Day,
        TimeOfDay,
        Moment,
    }

    public companion object {
        public val Number: ValueType = ValueType(Kind.Number, Dimension.None)
        public val Percent: ValueType = ValueType(Kind.Percent, Dimension.None)
        internal val Angle: ValueType = ValueType(Kind.Angle, Dimension.None, numerators = listOf(Dimension.None))
        public val Day: ValueType = ValueType(Kind.Day, Dimension.None)
        public val TimeOfDay: ValueType = ValueType(Kind.TimeOfDay, Dimension.None)
        public val Moment: ValueType = ValueType(Kind.Moment, Dimension.None)

        /** A quantity of a [dimension] that is written without a denominator. */
        internal fun quantity(dimension: Dimension): ValueType =
            ValueType(Kind.Quantity, dimension, numerators = listOf(dimension))

        /** A quantity with these written dimensions, or a number if they cancel. The number can be a ratio. */
        internal fun rate(dimension: Dimension, numerators: List<Dimension>, denominators: List<Dimension>): ValueType {
            val written = numerators + denominators
            return when {
                dimension.isNone && (denominators.isEmpty() || numerators.isEmpty()) && written.none { it.isNone } ->
                    Number

                written.size > MAX_WRITTEN_DIMENSIONS -> if (dimension.isNone) Number else quantity(dimension)

                else -> {
                    val kind = if (dimension.isNone && written.none { it.isNone }) Kind.Number else Kind.Quantity
                    ValueType(kind, dimension, numerators.inFixedOrder(), denominators.inFixedOrder())
                }
            }
        }
    }
}

private fun List<Dimension>.inFixedOrder(): List<Dimension> = if (size < 2) this else sortedBy { it.toString() }

/** The type of a value with this unit. */
internal fun UnitExpression.valueType(): ValueType {
    val numerators = mutableListOf<Dimension>()
    val denominators = mutableListOf<Dimension>()
    var dimension = Dimension.None
    for (factor in factors) {
        val (above, below) = if (factor.exponent > 0) numerators to denominators else denominators to numerators
        val exponent = Fraction.of(kotlin.math.abs(factor.exponent))
        val rate = factor.unit.rate
        if (rate != null && rate.written) {
            above += rate.numerator.power(exponent)
            below += rate.denominator.power(exponent)
        } else {
            above += factor.unit.dimension.power(exponent)
        }
        dimension *= factor.unit.dimension.power(Fraction.of(factor.exponent))
    }
    val single = factors.singleOrNull()?.takeIf { it.exponent == 1 }?.unit
    return ValueType(
        kind = ValueType.Kind.Quantity,
        dimension = dimension,
        numerators = numerators.inFixedOrder(),
        denominators = denominators.inFixedOrder(),
        impliedRate = single?.rate?.takeIf { !it.written },
        hasArbitraryZero = single?.hasArbitraryZero == true,
    )
}

/** The type of the product of two amounts. Equal dimensions cancel across the two sides, never inside one. */
internal operator fun ValueType.times(other: ValueType): ValueType {
    val numerators = numerators.toMutableList()
    val denominators = denominators.toMutableList()
    val newNumerators = other.numerators.filterNot { denominators.remove(it) }
    val newDenominators = other.denominators.filterNot { numerators.remove(it) }
    return ValueType.rate(
        dimension = dimension * other.dimension,
        numerators = numerators + newNumerators,
        denominators = denominators + newDenominators,
    )
}

/**
 * This type of the quotient of [left] and [right] with the dimension of [right] as a denominator even if [left]
 * cancels it, because the text still says "for each of these". A rate on the right side is not one denominator.
 */
internal fun ValueType.keeping(left: ValueType, right: ValueType): ValueType {
    val cancelled = right.numerators.filter { !it.isNone && it in left.numerators }
    return if (cancelled.isEmpty() || right.denominators.isNotEmpty()) {
        this
    } else {
        ValueType.rate(dimension, numerators + cancelled, denominators + cancelled)
    }
}

/** The type of this amount raised to a power. */
internal fun ValueType.power(exponent: Fraction): ValueType {
    val above = if (exponent.sign < 0) denominators else numerators
    val below = if (exponent.sign < 0) numerators else denominators
    val size = if (exponent.sign < 0) -exponent else exponent
    return if (exponent.sign == 0) {
        ValueType.Number
    } else {
        ValueType.rate(dimension.power(exponent), above.map { it.power(size) }, below.map { it.power(size) })
    }
}
