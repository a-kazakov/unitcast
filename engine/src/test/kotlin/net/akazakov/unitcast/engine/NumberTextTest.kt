package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.english.enUs
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.LocaleData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class NumberTextTest {
    private val numbers = NumberText(enUs)

    @Test
    fun `plain numbers have ten digits, and whole ones all of them`() {
        assertText(Precision.Plain, "1234567.891234" to "1,234,567.891", "1e20" to "100,000,000,000,000,000,000")
        assertText(Precision.Plain, "18446744073709551616" to "18,446,744,073,709,551,616")
        assertText(Precision.Plain, "0.1" to "0.1", "-0.5" to "−0.5", "0" to "0")
        assertEquals("0.6666666667", numbers.format(Fraction.of(2, 3), Precision.Plain))
    }

    @Test
    fun `quantities are exact if they are short, and rounded otherwise`() {
        assertText(Precision.Quantity, "26.8224" to "26.8224", "1.609344" to "1.61", "1609.344" to "1,609.34")
        assertText(Precision.Quantity, "0.000123456789" to "0.000123", "0.05" to "0.05", "999.9999" to "1,000")
    }

    @Test
    fun `money has cents`() {
        assertText(Precision.Money, "22" to "22.00", "1234.565" to "1,234.57", "0.1" to "0.10")
        assertText(Precision.Money, "0.0012345" to "0.00123")
        assertText(Precision.PreciousMoney, "0.000204342123" to "0.000204342", "12.3456789" to "12.3457")
        assertText(Precision.PreciousMoney, "1.5" to "1.5")
    }

    @Test
    fun `very large and very small numbers have an exponent`() {
        assertText(Precision.Quantity, "1.602176634e-19" to "1.60218e-19", "-9.99e29" to "−9.99e29")
        assertText(Precision.Plain, "1e21" to "1e21", "9.99999999999e-8" to "1e-7", "1e-7" to "0.0000001")
        assertText(Precision.Money, "1e25" to "1e25")
    }

    @Test
    fun `digits in another base end after some places`() {
        assertEquals("ff", numbers.digits(Fraction.of(255), 16))
        assertEquals("−101", numbers.digits(Fraction.of(-5), 2))
        assertEquals("0.1", numbers.digits(Fraction.of(1, 2), 2))
        assertEquals("0.000110011001", numbers.digits(Fraction.of(1, 10), 2))
        assertEquals("0", numbers.digits(Fraction.Zero, 2))
        assertEquals("0.0000000000001", numbers.digits(Fraction.of(1, 8192), 2))
    }

    @Test
    fun `the locale chooses the separators`() {
        val german = NumberText(LocaleData("DE", ',', '.', DateOrder.DayFirst))
        val ungrouped = NumberText(LocaleData("XX", ',', null, DateOrder.DayFirst))
        val value = Fraction.of(BigDecimal("1234567.5"))

        assertEquals("1.234.567,5", german.format(value, Precision.Plain))
        assertEquals("1234567,5", ungrouped.format(value, Precision.Plain))
        assertEquals("1234567,5", german.ungrouped(value))
    }

    private fun assertText(precision: Precision, vararg texts: Pair<String, String>) {
        texts.forEach { (number, text) ->
            assertEquals(text, numbers.format(Fraction.of(BigDecimal(number)), precision), number)
        }
    }
}
