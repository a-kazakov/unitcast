package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.units.absolute
import net.akazakov.unitcast.units.compareTo
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/** Known digits are in the tests of the engine. These compare the two kinds of arithmetic with each other. */
class LongMathTest {
    private val long = LongMath(40)
    private val everywhere = listOf("0", "1e-9", "0.1", "0.5", "0.9999", "1", "1.4", "1.6", "3.1", "4.8", "6.3", "30")
        .flatMap { listOf(it, "-$it") }.map { Fraction.of(BigDecimal(it)) }
    private val one = Fraction.of(1)
    private val error = Fraction.of(BigDecimal("1e-13"))

    private fun numbersFor(function: RealFunction) = when (function) {
        RealFunction.ArcSine, RealFunction.ArcCosine -> everywhere.filter { it.absolute() <= one }
        RealFunction.InverseHyperbolicTangent -> everywhere.filter { it.absolute() < one }
        RealFunction.InverseHyperbolicCosine -> everywhere.filter { it >= one }
        else -> everywhere
    }

    @Test
    fun `all functions are those of the machine`() {
        RealFunction.entries.forEach { function ->
            numbersFor(function).forEach {
                val expected = function(MachineMath.of(it)).roundedNearZero()
                val difference = (function(long.of(it)).roundedNearZero() - expected).absolute()
                assertTrue(difference <= (expected.absolute() + one) * error, "$function of $it")
            }
        }
    }

    @Test
    fun `logarithms of numbers of any size`() {
        listOf("1e-4000", "1e-9", "0.5", "0.99999", "1", "1.00001", "1.5", "2.9", "1000", "7e4000").forEach {
            val value = Fraction.of(BigDecimal(it))
            val expected = MachineMath.logarithm(value).rounded()
            val difference = (long.logarithm(value).rounded() - expected).absolute()
            assertTrue(difference <= (expected.absolute() + one) * error, it)
        }
    }

    @Test
    fun `an angle in every direction`() {
        val sides = listOf("-3", "-1", "-0.001", "0", "0.001", "1", "3").map { Fraction.of(BigDecimal(it)) }
        sides.forEach { ordinate ->
            sides.filter { it.sign != 0 || ordinate.sign != 0 }.forEach { abscissa ->
                val (expected, angle) = listOf(MachineMath, long).map { math ->
                    math.of(ordinate).angleAt(math.of(abscissa)).rounded()
                }
                assertTrue((angle - expected).absolute() < error, "$ordinate, $abscissa")
            }
        }
    }

    @Test
    fun `an exact result is exact`() {
        val sixth = long.of(long.pi) / long.of(Fraction.of(6))
        assertEquals(Fraction.of(1, 2), RealFunction.Sine(sixth).rounded())
        assertEquals(Fraction.Zero, RealFunction.Sine(long.of(long.pi)).roundedNearZero())
        assertEquals(Fraction.of(45), RealFunction.ArcTangent(long.of(one)).inDegrees().rounded())
    }
}
