package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.lapse
import net.akazakov.unitcast.parser.core.stretch
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DimensionTest {
    @Test
    fun `products and quotients add and subtract exponents`() {
        assertEquals(stretch.power(Fraction.of(3)), stretch * stretch * stretch)
        assertEquals(stretch, stretch * lapse / lapse)
        assertEquals(stretch * lapse, lapse * stretch)
        assertEquals((lapse / stretch).hashCode(), (stretch / lapse).inverse().hashCode())
        assertEquals(lapse / stretch, (stretch / lapse).inverse())
    }

    @Test
    fun `roots give fractional exponents`() {
        val root = stretch.power(Fraction.of(1, 2))

        assertEquals(stretch, root * root)
        assertFalse(root == stretch)
    }

    @Test
    fun `everything that cancels is the dimension of a number`() {
        assertEquals(Dimension.None, stretch / stretch)
        assertEquals(Dimension.None, stretch.power(Fraction.Zero))
        assertTrue(Dimension(mapOf(BaseDimension("stretch") to Fraction.Zero)).isNone)
    }
}
