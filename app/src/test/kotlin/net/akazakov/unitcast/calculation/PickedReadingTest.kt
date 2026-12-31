package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.parser.core.Span
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.WordReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading
import net.akazakov.unitcast.units.UnitData
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.math.BigDecimal

class PickedReadingTest {
    @Test
    fun `a pick survives storage`() {
        val factors = listOf(TemplateFactor(UnitData.unit("mile"), 1), TemplateFactor(UnitData.unit("hour"), -1))
        val reading = UnitReading(factors, BigDecimal("12"))
        val pick = PickedReading.of(Span(2, 4), reading)
        val restored = PickedReading.decoded(pick.encoded())
        assertEquals(pick, restored)
        assertEquals(reading, restored?.toChoice()?.reading)
    }

    @Test
    fun `a picked place survives storage`() {
        val reading = ZoneReading("Birmingham, Alabama")
        val pick = PickedReading.of(Span(7, 17), reading, isDefault = true)
        assertEquals(pick, PickedReading.decoded(pick.encoded()))
        assertEquals(reading, pick.toChoice()?.reading)
    }

    @Test
    fun `a picked meaning that does not denote a unit survives storage`() {
        val reading = WordReading("mil=1000")
        val pick = PickedReading.of(Span(2, 5), reading)
        assertEquals(pick, PickedReading.decoded(pick.encoded()))
        assertEquals(reading, pick.toChoice()?.reading)
    }

    @Test
    fun `a pick of an unknown unit is ignored`() {
        assertNull(PickedReading(0, 1, "1*no-such-unit^1").toChoice())
        assertNull(PickedReading.decoded("garbage"))
    }

    @Test
    fun `an edit around the word keeps the pick and an edit of the word does not`() {
        val picks = listOf(PickedReading(2, 4, "1*ounce^1"))
        assertEquals(picks, picks.keptAfterEdit("8 oz", "8 oz in"))
        assertEquals(picks, picks.keptAfterEdit("8 oz", "9 oz"))
        assertEquals(listOf(PickedReading(4, 6, "1*ounce^1")), picks.keptAfterEdit("8 oz", "1.8 oz"))
        assertEquals(listOf(PickedReading(1, 3, "1*ounce^1")), picks.keptAfterEdit("8 oz", " oz"))
        assertEquals(emptyList<PickedReading>(), picks.keptAfterEdit("8 oz", "8 lb"))
        assertEquals(emptyList<PickedReading>(), picks.keptAfterEdit("8 oz", ""))
    }

    @Test
    fun `a default reading is stored, moves with its word, and forces nothing`() {
        val pick = PickedReading(2, 4, "1*ounce^1", isDefault = true)
        assertEquals(pick, PickedReading.decoded(pick.encoded()))
        assertEquals(listOf(pick), listOf(pick).keptAfterEdit("8 oz", "8 oz in"))
        val options = optionsOf(1, listOf(pick), emptyMap())
        assertEquals(0, options.choices.size)
        assertEquals(1, options.readings.size)
    }
}
