package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason
import net.akazakov.unitcast.parser.core.tree.Target
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.toDecimal
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test

class ArithmeticTest {
    @Test
    fun `sums are exact and keep the left unit`() {
        assertEquals(decimal("0.3"), real(number("0.1") + number("0.2")))
        assertSame(quantity("9.609344 kilometer"), quantity("8 kilometer") + quantity("1 mile"))
        assertEquals("kilometer", sourceOf(quantity("8 kilometer") + quantity("1 mile")))
        assertEquals("mile", sourceOf(quantity("1 mile") - quantity("1 kilometer")))
    }

    @Test
    fun `a percentage is a part of a hundred`() {
        assertSame(number("0.2"), percent("20"))
        assertEquals(Target.Percent, amount(percent("10") + percent("20")).source)
        assertEquals("USD", sourceOf(percent("20") * quantity("80 USD")))
    }

    @Test
    fun `a degree on the right of a sum is a step`() {
        assertSame(quantity("25 celsius"), quantity("20 celsius") + quantity("5 celsius"))
        assertSame(quantity("15 celsius"), quantity("20 celsius") - quantity("9 fahrenheit"))
        assertSame(quantity("293.15 kelvin"), quantity("20 celsius"))
        assertSame(quantity("30 kelvin"), quantity("10 kelvin") * number("3"))
        assertSame(quantity("1 joule/celsius"), quantity("1 joule/kelvin"))
    }

    @Test
    fun `a temperature on a scale cannot be multiplied, and none is below absolute zero`() {
        val warm = quantity("20 celsius")

        listOf(warm * number("2"), number("2") * warm, warm / number("2"), -warm, warm power number("2")).forEach {
            assertEquals(Reason.OutOfDomain, reason(it))
        }
        assertEquals(Reason.OutOfDomain, reason(quantity("-1 kelvin")))
        assertEquals(Reason.OutOfDomain, reason(warm - quantity("300 celsius")))
    }

    @Test
    fun `degrees that come out of a product are a step`() {
        val step = quantity("5 celsius/hour") * quantity("3 hour")

        assertSame(quantity("15 celsius"), step)
        assertSame(quantity("30 celsius"), step * number("2"))
        assertSame(quantity("5 celsius"), step / number("3"))
        assertSame(quantity("35 celsius"), quantity("20 celsius") + step)
        assertSame(quantity("35 celsius"), step + quantity("20 celsius"))
    }

    @Test
    fun `a division by zero is infinite, or has no value`() {
        assertEquals(Scalar.Infinite.Positive, amount(quantity("1 meter") / number("0")).value)
        assertEquals("meter", sourceOf(quantity("1 meter") / number("0")))
        assertEquals(Scalar.Infinite.Positive, amount(number("0") power number("-1")).value)
        assertEquals(Reason.Undefined, reason(number("0") / number("0")))
        assertEquals(Reason.OutOfDomain, reason(number("0") power number("0")))
        assertSame(number("0"), number("0") power number("0.3"))
    }

    @Test
    fun `powers and roots change the unit with the value`() {
        assertEquals("meter^2", sourceOf(quantity("3 meter") power number("2")))
        assertSame(quantity("9 meter^2"), quantity("3 meter") power number("2"))
        assertEquals("foot", sourceOf(quantity("9 foot^2") power number("0.5")))
        assertNull(sourceOf(quantity("9 foot") power number("0")))
    }

    @Test
    fun `the root of a length is a step on the way, but not a result`() {
        val root = quantity("9 meter") power number("0.5")

        assertSame(quantity("9 meter"), root * root)
        assertNull(sourceOf(root * root))
        assertEquals(Reason.OutOfDomain, reason(root))
    }

    @Test
    fun `turns and radians meet in the unit of the answer`() {
        assertSame(quantity("1 hertz"), quantity("60 revolution/minute") into "hertz")
        assertSame(quantity("90 beat/minute"), quantity("60 beat/minute") + quantity("30 revolution/minute"))
        val power = real(quantity("300 newton-meter") * quantity("3000 revolution/minute"))
        assertEquals("94247.77961", power.toDecimal(10).toPlainString())
    }

    @Test
    fun `a target with the inverse dimension takes the reciprocal`() {
        assertSame(quantity("0.1 hour/kilometer"), quantity("10 kilometer/hour") into "hour/kilometer")
        assertEquals(Scalar.Infinite.Positive, amount(quantity("0 mile/gallon") into "liter-per-100-km").value)
        assertEquals(
            "meter",
            ((amount(quantity("1 mile") into "meter").target as Target.Unit).expression.factors.single().unit.id),
        )
    }

    @Test
    fun `a conversion keeps the value and sets the target`() {
        val converted = amount(quantity("1 mile") into "meter")

        assertSame(quantity("1609.344 meter"), quantity("1 mile"))
        assertEquals("meter", (converted.target as Target.Unit).expression.key())
    }

    @Test
    fun `money needs a rate`() {
        assertSame(quantity("12.5 USD"), quantity("10 EUR"))
        assertEquals(Reason.MissingRate, reason(quantity("10 GBP")))
        assertEquals(Reason.MissingRate, reason(quantity("10 EUR") into "GBP"))
    }
}
