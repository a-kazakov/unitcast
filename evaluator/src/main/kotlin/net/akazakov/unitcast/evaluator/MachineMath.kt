package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.Pi
import net.akazakov.unitcast.units.toDecimal
import java.math.BigDecimal
import java.math.BigInteger
import java.math.MathContext
import java.math.RoundingMode
import kotlin.math.acos
import kotlin.math.acosh
import kotlin.math.asin
import kotlin.math.asinh
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.atanh
import kotlin.math.cos
import kotlin.math.cosh
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.sinh
import kotlin.math.tanh

private const val WORKING_DIGITS = 40
private const val MIN_NORMAL = 1e-300

/** Digits of a double that are not noise. */
private val doubleDigits = MathContext(15)

/** The functions of the machine, and constants and roots with more digits than those. */
internal object MachineMath : RealMath {
    override val pi: Fraction = Pi
    override val e: Fraction =
        Fraction.of(BigDecimal("2.71828182845904523536028747135266249775724709369995957496696763"))
    override val rootDigits: Int = 40
    override val exactBits: Int = 20_000
    override val powerDigits: Int = 50
    override val noise: Fraction = Fraction.of(BigDecimal("1e-13"))

    override fun of(value: Fraction): MachineReal = MachineReal(value.toDecimal(WORKING_DIGITS).toDouble())

    override fun logarithm(value: Fraction): MachineReal {
        val double = of(value).value
        return when {
            double.isFinite() && double > MIN_NORMAL -> MachineReal(ln(double))
            else -> MachineReal(logarithm(value.numerator) - logarithm(value.denominator))
        }
    }

    private fun logarithm(value: BigInteger): Double {
        val shift = maxOf(0, value.bitLength() - 1000)
        return ln(value.shiftRight(shift).toDouble()) + shift * ln(2.0)
    }
}

internal class MachineReal(val value: Double) : Real {
    override fun times(other: Real): Real = MachineReal(value * other.double)

    override fun div(other: Real): Real = MachineReal(value / other.double)

    override fun unaryMinus(): Real = MachineReal(-value)

    override fun under(function: RealFunction): Real = MachineReal(
        when (function) {
            RealFunction.Exponential -> exp(value)
            RealFunction.Sine -> sin(value)
            RealFunction.Cosine -> cos(value)
            RealFunction.HyperbolicSine -> sinh(value)
            RealFunction.HyperbolicCosine -> cosh(value)
            RealFunction.HyperbolicTangent -> tanh(value)
            RealFunction.ArcSine -> asin(value)
            RealFunction.ArcCosine -> acos(value)
            RealFunction.ArcTangent -> atan(value)
            RealFunction.ArcCotangent -> atan2(1.0, value)
            RealFunction.InverseHyperbolicSine -> asinh(value)
            RealFunction.InverseHyperbolicCosine -> inverseCosine()
            RealFunction.InverseHyperbolicTangent -> atanh(value)
        },
    )

    private fun inverseCosine(): Double = if (value < 1) fail(Reason.OutOfDomain) else acosh(value)

    override fun angleAt(abscissa: Real): Real = MachineReal(atan2(value, abscissa.double))

    override fun inDegrees(): Real = MachineReal(Math.toDegrees(value))

    override fun rounded(): Fraction =
        if (value.isFinite()) Fraction.of(BigDecimal(value).round(doubleDigits)) else fail(Reason.TooLarge)

    override fun roundedNearZero(): Fraction {
        // It comes from a number that is too large for the machine, times zero.
        if (value.isNaN()) fail(Reason.TooLarge)
        val places =
            BigDecimal.valueOf(value.coerceIn(-1.0, 1.0)).setScale(doubleDigits.precision, RoundingMode.HALF_EVEN)
        return if (places.signum() == 0) Fraction.Zero else rounded()
    }

    private val Real.double: Double get() = (this as MachineReal).value
}
