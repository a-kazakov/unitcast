package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

/** Relations from the definitions of the units, written down independently of `units.txt`. */
class KnownFactorsTest {
    private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8")))
    private val conversion = Conversion(rates)

    private val exact =
        listOf(
            "mile = 1609.344 meter",
            "nautical-mile = 1852 meter",
            "yard = 0.9144 meter",
            "light-year = 9460730472580800 meter",
            "furlong = 220 yard",
            "gallon = 231 inch^3",
            "gallon = 16 cup",
            "gallon = 128 fluid-ounce",
            "cup = 48 teaspoon",
            "imperial-gallon = 4.54609 liter",
            "oil-barrel = 42 gallon",
            "acre = 43560 foot^2",
            "hectare = 10000 meter^2",
            "acre-foot = 43560 foot^3",
            "cord = 128 foot^3",
            "pound = 453.59237 gram",
            "pound = 16 ounce",
            "pound = 7000 grain",
            "troy-ounce = 31.1034768 gram",
            "stone = 14 pound",
            "long-ton = 2240 pound",
            "year = 365 day",
            "year-average = 365.2425 day",
            "week = 168 hour",
            "mile/hour = 0.44704 meter/second",
            "knot = 1.852 kilometer/hour",
            "light-speed = 299792458 meter/second",
            "standard-gravity = 9.80665 meter/second^2",
            "pound-force = 4.4482216152605 newton",
            "newton = 1 kilogram*meter/second^2",
            "newton = 100000 dyne",
            "newton-meter = 1 joule",
            "watt-hour = 3600 joule",
            "kilocalorie = 4184 joule",
            "foot-pound = 1.3558179483314004 joule",
            "horsepower = 550 foot-pound/second",
            "horsepower-hour = 1980000 foot-pound",
            "kilowatt-hour = 3.6 megajoule",
            "electronvolt = 1.602176634e-19 joule",
            "bar = 100 kilopascal",
            "atmosphere = 760 torr",
            "atmosphere = 1013.25 millibar",
            "watt = 1 volt*ampere",
            "volt = 1 ohm*ampere",
            "coulomb = 1 farad*volt",
            "ampere-hour = 3600 coulomb",
            "megabit/second = 0.125 megabyte/second",
            "gibibyte = 1073741824 byte",
            "revolution = 360 degree",
            "degree = 3600 arcsecond",
            "curie = 37 gigabecquerel",
            "gray = 100 rad",
            "sievert = 100 rem",
            "phot = 10000 lux",
            "foot-candle = 1 lumen/foot^2",
            "USD = 0.8 EUR",
            "USD = 100 US-cent",
        )

    @Test
    fun `sizes agree with the definitions`() {
        exact.forEach { relation ->
            val (left, amount, right) = relation.replace(" = ", " ").split(" ")
            assertEquals(factorOf(left), Fraction.of(BigDecimal(amount)) * factorOf(right), relation)
        }
    }

    @Test
    fun `temperatures agree at their fixed points`() {
        val boiling = Fraction.of(BigDecimal("373.15"))
        val absoluteZero = Fraction.Zero

        assertEquals(boiling, kelvins("100", "celsius"))
        assertEquals(boiling, kelvins("212", "fahrenheit"))
        assertEquals(boiling, kelvins("80", "reaumur"))
        assertEquals(boiling, kelvins("671.67", "rankine"))
        assertEquals(absoluteZero, kelvins("-273.15", "celsius"))
        assertEquals(absoluteZero, kelvins("-459.67", "fahrenheit"))
    }

    @Test
    fun `a mile for each gallon is the inverse of 235 liters for 100 kilometers`() {
        val liters = Fraction.One / factorOf("mile/gallon") / factorOf("liter-per-100-km")

        assertEquals(BigDecimal("235.214583"), liters.toDecimal(9))
    }

    @Test
    fun `sixty revolutions in a minute are one hertz`() {
        val speed = UnitData.expression("revolution/minute")
        val frequency = UnitData.expression("hertz")
        val turns = conversion.turnFactor(speed, frequency)

        assertEquals(Fraction.One, Fraction.of(60) * factorOf("revolution/minute") * turns / factorOf("hertz"))
        assertEquals(Fraction.One, turns * conversion.turnFactor(frequency, speed))
        assertEquals(Fraction.One, conversion.turnFactor(speed, UnitData.expression("radian/second")))
    }

    @Test
    fun `a currency without a rate has no size`() {
        assertEquals(null, conversion.factorOf(UnitData.expression("GBP/hour")))
    }

    private fun factorOf(unit: String): Fraction = checkNotNull(conversion.factorOf(UnitData.expression(unit))) { unit }

    private fun kelvins(amount: String, unit: String): Fraction {
        val expression = UnitData.expression(unit)
        return Fraction.of(BigDecimal(amount)) * factorOf(unit) + conversion.zeroOf(expression)
    }
}
