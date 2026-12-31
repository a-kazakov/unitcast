package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.compareTo

private val half = Fraction.of(1, 2)
private val two = Fraction.of(2)
internal val rightAngle: ExactNumber = checkNotNull(ExactNumber.Pi * ExactNumber.of(half))

/** (√[first] + [sign]√[second]) / 4. */
private fun quarterOfRoots(first: Int, second: Int, sign: Int): ExactNumber {
    val (left, right) = listOf(first, second).map { checkNotNull(ExactNumber.of(Fraction.of(it)).power(half)) }
    return checkNotNull((if (sign < 0) left - right else left + right)?.times(ExactNumber.of(Fraction.of(1, 4))))
}

/** The cosines of angles up to a right angle that have a simple one. An angle is a fraction of pi. */
private val cosines: Map<Fraction, ExactNumber> = mapOf(
    Fraction.Zero to ExactNumber.One,
    Fraction.of(1, 12) to quarterOfRoots(6, 2, sign = 1),
    Fraction.of(1, 6) to checkNotNull(ExactNumber.of(Fraction.of(3, 4)).power(half)),
    Fraction.of(1, 5) to quarterOfRoots(5, 1, sign = 1),
    Fraction.of(1, 4) to checkNotNull(ExactNumber.of(half).power(half)),
    Fraction.of(1, 3) to ExactNumber.of(half),
    Fraction.of(2, 5) to quarterOfRoots(5, 1, sign = -1),
    Fraction.of(5, 12) to quarterOfRoots(6, 2, sign = -1),
    half to ExactNumber.Zero,
)

internal fun cosine(angle: ExactNumber): ExactNumber? {
    val share = angle.shareOfPi ?: return null
    val inTurn = share - floor(share / two).toFraction() * two
    val upToHalfTurn = if (inTurn > Fraction.One) two - inTurn else inTurn
    return if (upToHalfTurn > half) cosines[Fraction.One - upToHalfTurn]?.let { -it } else cosines[upToHalfTurn]
}

internal fun sine(angle: ExactNumber): ExactNumber? = (angle - rightAngle)?.let(::cosine)

internal fun tangent(angle: ExactNumber): ExactNumber? = sine(angle)?.dividedBy(cosine(angle))

internal fun arcCosine(value: ExactNumber): ExactNumber? {
    val share = shareWith(value, cosines) ?: shareWith(-value, cosines)?.let { Fraction.One - it }
    return share?.let(::angleOf)
}

internal fun arcSine(value: ExactNumber): ExactNumber? = arcCosine(value)?.let { rightAngle - it }

private val tangents: Map<Fraction, ExactNumber> =
    cosines.keys.mapNotNull { share -> angleOf(share)?.let(::tangent)?.let { share to it } }.toMap()

internal fun arcTangent(value: ExactNumber): ExactNumber? {
    val share = shareWith(value, tangents) ?: shareWith(-value, tangents)?.let { -it }
    return share?.let(::angleOf)
}

private fun angleOf(share: Fraction): ExactNumber? = ExactNumber.Pi * ExactNumber.of(share)

private fun shareWith(value: ExactNumber, values: Map<Fraction, ExactNumber>): Fraction? =
    values.entries.find { it.value == value }?.key
