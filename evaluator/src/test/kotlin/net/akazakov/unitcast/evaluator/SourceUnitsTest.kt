package net.akazakov.unitcast.evaluator

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class SourceUnitsTest {
    @Test
    fun `a plain factor changes nothing`() {
        assertEquals("mile", sourceOf(quantity("5 mile") * number("2")))
        assertEquals("mile", sourceOf(number("2") * quantity("5 mile")))
        assertEquals("mile", sourceOf(quantity("5 mile") / number("2")))
        assertEquals("/second", sourceOf(number("1") / quantity("5 second")))
    }

    @Test
    fun `units of one dimension become the first of them`() {
        assertEquals("mile^2", sourceOf(quantity("5 mile") * quantity("2 kilometer")))
        assertEquals("USD", sourceOf(quantity("14 USD/hour") * quantity("2 day")))
        assertNull(sourceOf(quantity("5 mile") / quantity("2 kilometer")))
    }

    @Test
    fun `one unit with the dimension of the result is enough`() {
        assertEquals("hour", sourceOf(quantity("240 mile") / quantity("60 mile/hour")))
        assertEquals("USD/hour", sourceOf(quantity("240 USD") / quantity("60 hour")))
    }

    @Test
    fun `units that cancel out leave a number, but angles stay`() {
        assertNull(sourceOf(quantity("1 hertz") * quantity("3 second")))
        assertEquals("revolution", sourceOf(quantity("60 revolution/minute") * quantity("2 minute")))
    }

    @Test
    fun `turns divided by a time are still turns`() {
        val calculated = quantity("60 revolution") / quantity("1 minute")

        assertEquals("revolution/minute", sourceOf(calculated))
        assertSame(quantity("1 hertz"), calculated into "hertz")
        assertSame(quantity("1 hertz"), (quantity("1 minute") / quantity("60 revolution")) into "hertz")
        assertSame(quantity("1 hertz"), (quantity("21600 degree") / quantity("1 minute")) into "hertz")
        assertEquals("revolution/meter", sourceOf(quantity("10 revolution") / quantity("5 meter")))
    }

    @Test
    fun `angles cancel out, and a length times an angle is a length`() {
        assertEquals("minute", sourceOf(quantity("360 degree") / quantity("60 revolution/minute")))
        assertEquals("meter", sourceOf(quantity("10 meter") * quantity("2 radian")))
    }

    @Test
    fun `a side of unknown unit does not take the unit of the other`() {
        val root = quantity("9 foot") power number("0.5")
        val unknown = root * root

        assertNull(sourceOf(unknown * quantity("2 second")))
        assertNull(sourceOf(quantity("2 second") / unknown))
        assertNull(sourceOf(unknown / quantity("2 second")))
    }

    @Test
    fun `a written unit stays as it is`() {
        assertEquals("kilometer/megaparsec/second", sourceOf(quantity("70 kilometer/second/megaparsec")))
    }
}
