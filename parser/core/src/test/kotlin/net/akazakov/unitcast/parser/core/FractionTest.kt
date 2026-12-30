package net.akazakov.unitcast.parser.core

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows
import java.math.BigDecimal

class FractionTest {
    private val half = Fraction.of(1, 2)
    private val third = Fraction.of(1, 3)

    @Test
    fun `the terms are the lowest and the denominator is positive`() {
        assertEquals(half, Fraction.of(3, 6))
        assertEquals("-1/2", Fraction.of(2, -4).toString())
        assertEquals("2", Fraction.of(-6, -3).toString())
        assertEquals(Fraction.Zero, Fraction.of(0, -7))
        assertEquals(half.hashCode(), Fraction.of(5, 10).hashCode())
    }

    @Test
    fun `arithmetic is exact`() {
        assertEquals(Fraction.of(5, 6), half + third)
        assertEquals(Fraction.of(1, 6), half - third)
        assertEquals(Fraction.of(1, 6), half * third)
        assertEquals(Fraction.of(3, 2), half / third)
        assertEquals(listOf(-1, 0, 1), listOf(-half, half - half, half).map { it.sign })
    }

    @Test
    fun `a decimal number is a fraction whatever its scale is`() {
        assertEquals(Fraction.of(1, 8), Fraction.of(BigDecimal("0.1250")))
        assertEquals(Fraction.of(-1200), Fraction.of(BigDecimal("-1.2e3")))
    }

    @Test
    fun `there is no division by zero`() {
        assertThrows<IllegalArgumentException> { Fraction.of(1, 0) }
        assertThrows<IllegalArgumentException> { half / Fraction.Zero }
    }
}
