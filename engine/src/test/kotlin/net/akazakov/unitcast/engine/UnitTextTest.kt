package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.LanguageSet
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class UnitTextTest {
    private val unitText = LanguageSet(listOf("en"), shown = "en").let { UnitText(it.units, it.zones) }

    @Test
    fun `units are symbols with exponents and slashes`() {
        assertEquals("km/h", text("kilometer/hour"))
        assertEquals("lb/ft³", text("pound/foot^3"))
        assertEquals("kg·m/s²", text("kilogram*meter/second^2"))
        assertEquals("USD/ft²/mo", text("USD/foot^2/month"))
    }

    @Test
    fun `some compound units have a name`() {
        assertEquals("mph", text("mile/hour"))
        assertEquals("psi", text("pound-force/inch^2"))
    }

    @Test
    fun `units without a symbol are words in the right number`() {
        assertEquals("days", text("day"))
        assertEquals("day", text("day", UnitPlace.After(BigDecimal.ONE)))
        assertEquals("people/km²", text("person/kilometer^2"))
        assertEquals("cups/day", text("cup/day"))
    }

    @Test
    fun `a unit that only divides has negative exponents`() {
        val perArea = UnitData.expression("meter^2").factors.map { it.copy(exponent = -it.exponent) }

        assertEquals("m⁻²", unitText.symbol(UnitData.expression("meter").copy(factors = perArea)))
    }

    private fun text(unit: String, place: UnitPlace = UnitPlace.After(null)) =
        unitText.symbol(UnitData.expression(unit), place)
}
