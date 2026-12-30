package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigDecimal

/** A number. It is real in the ordinary case, but it may have an imaginary part, or be infinite. */
public sealed interface Scalar {
    public data class Finite(val real: Fraction, val imaginary: Fraction = Fraction.Zero) : Scalar {
        public val isReal: Boolean get() = imaginary.sign == 0
    }

    /** What a function gets close to where it exceeds every number. */
    public enum class Infinite : Scalar { Positive, Negative }

    public companion object {
        public val Zero: Scalar = Finite(Fraction.Zero)
        public val One: Scalar = Finite(Fraction.One)
        public val ImaginaryUnit: Scalar = Finite(Fraction.Zero, Fraction.One)
    }
}

/** The number itself if it is an ordinary one, or `null`. */
public fun Scalar.realOrNull(): Fraction? = (this as? Scalar.Finite)?.takeIf { it.isReal }?.real

/** The number itself for an operation that only knows ordinary ones. */
internal fun Scalar.real(): Fraction = withoutNoise().realOrNull() ?: fail(Reason.OutOfDomain)

internal fun Fraction.toScalar(): Scalar = Scalar.Finite(this)

internal val Scalar.isZero: Boolean get() = this is Scalar.Finite && isReal && real.sign == 0

/** -1, 0 or 1. A complex number has none. */
internal fun Scalar.sign(): Int = when (this) {
    Scalar.Infinite.Positive -> 1
    Scalar.Infinite.Negative -> -1
    is Scalar.Finite -> real().sign
}

internal fun infinity(sign: Int): Scalar = if (sign < 0) Scalar.Infinite.Negative else Scalar.Infinite.Positive

/** The order on the line of numbers, on which complex numbers have no place. */
internal val lineOfNumbers: Comparator<Scalar> = Comparator { left, right ->
    if (left is Scalar.Finite && right is Scalar.Finite) {
        left.real().compareTo(right.real())
    } else {
        left.side.compareTo(right.side)
    }
}

/** The end of the line where the number is, or 0. */
private val Scalar.side: Int
    get() = when (this) {
        Scalar.Infinite.Positive -> 1
        Scalar.Infinite.Negative -> -1
        is Scalar.Finite -> if (isReal) 0 else fail(Reason.OutOfDomain)
    }

/** A part that is so much smaller than the other one is an error of the machine. */
private val noise = Fraction.of(BigDecimal("1e-13"))

internal fun Scalar.withoutNoise(): Scalar = if (this is Scalar.Finite) withoutNoise() else this

internal fun Scalar.Finite.withoutNoise(): Scalar.Finite = when {
    isReal -> this
    imaginary.absolute() < real.absolute() * noise -> Scalar.Finite(real)
    real.absolute() < imaginary.absolute() * noise -> Scalar.Finite(Fraction.Zero, imaginary)
    else -> this
}
