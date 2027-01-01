package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import java.math.BigInteger

/** A whole number that has no factor below this one, but is less than its square, is a prime. */
private const val FACTOR_LIMIT = 1000L

private val highest = Fraction.of(MAX_DEGREE)

/** The product of powers of pi, e and [primes]. In a number, the exponents of the primes are between 0 and 1. */
internal data class Irrational(
    val powerOfPi: Fraction,
    val powerOfE: Fraction,
    val primes: Map<BigInteger, Fraction>,
) {
    operator fun times(other: Irrational): Irrational = Irrational(
        powerOfPi + other.powerOfPi,
        powerOfE + other.powerOfE,
        (primes.keys + other.primes.keys).associateWith { exponentOf(it) + other.exponentOf(it) },
    )

    private fun exponentOf(prime: BigInteger): Fraction = primes[prime] ?: Fraction.Zero

    fun power(exponent: Fraction): Irrational =
        Irrational(powerOfPi * exponent, powerOfE * exponent, primes.mapValues { it.value * exponent })

    /**
     * The same product times a [size], with all whole powers of the primes in the size. `null` if it has another power
     * of pi or e than a whole one, a very high power or root, or needs more than [bits].
     */
    fun simplified(size: Fraction, bits: Int): Pair<Irrational, Fraction>? {
        val whole = primes.mapValues { (_, exponent) -> floor(exponent) }
        val length = whole.entries.sumOf { (prime, power) -> power.abs() * prime.bitLength().toBigInteger() }
        val areSimple = listOf(powerOfPi, powerOfE).all { it.denominator == BigInteger.ONE && it.absolute() <= highest }
        if (!areSimple || degree() > highest.numerator || length > bits.toBigInteger()) return null
        val factor = whole.entries.fold(size) { result, (prime, power) ->
            val part = prime.pow(power.abs().toInt()).toFraction()
            if (power.signum() < 0) result / part else result * part
        }
        val roots = primes.mapValues { (prime, exponent) -> exponent - whole.getValue(prime).toFraction() }
        return Irrational(powerOfPi, powerOfE, roots.filterValues { it.sign != 0 }) to factor
    }

    /** The degree of all roots as one. A decimal exponent, such as 0.3333333333, has a huge one. */
    private fun degree(): BigInteger = primes.values.map { it.denominator }.fold(BigInteger.ONE, ::leastCommonMultiple)

    /** All roots as one. */
    fun times(size: Fraction): ExactNumber.Term {
        val degree = degree().toInt()
        val radicand = primes.entries.fold(BigInteger.ONE) { product, (prime, exponent) ->
            product * prime.pow((exponent * Fraction.of(degree)).numerator.toInt())
        }
        return ExactNumber.Term(size, degree, radicand, powerOfPi.numerator.toInt(), powerOfE.numerator.toInt())
    }

    companion object {
        val None = ofPrimes(emptyMap())
        val Pi = None.copy(powerOfPi = Fraction.One)
        val E = None.copy(powerOfE = Fraction.One)

        private fun ofPrimes(primes: Map<BigInteger, Fraction>) = Irrational(Fraction.Zero, Fraction.Zero, primes)

        /** A positive [value] as a product of primes, or `null` if they are too large to find. */
        fun of(value: Fraction): Irrational? {
            val below = primesOf(value.denominator)?.let { ofPrimes(it).power(Fraction.of(-1)) }
            return primesOf(value.numerator)?.let { above -> below?.times(ofPrimes(above)) }
        }

        private fun primesOf(number: BigInteger): Map<BigInteger, Fraction>? {
            var rest = number
            val primes = mutableMapOf<BigInteger, Fraction>()
            for (factor in (2..FACTOR_LIMIT).map(BigInteger::valueOf)) {
                var count = 0
                while (rest.mod(factor).signum() == 0) {
                    rest /= factor
                    count++
                }
                if (count > 0) primes[factor] = Fraction.of(count)
                if (rest == BigInteger.ONE) break
            }
            if (rest != BigInteger.ONE) primes[rest] = Fraction.One
            return primes.takeIf { rest < BigInteger.valueOf(FACTOR_LIMIT * FACTOR_LIMIT) }
        }
    }
}
