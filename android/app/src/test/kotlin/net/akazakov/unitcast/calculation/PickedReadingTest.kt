package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.bindings.Span
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PickedReadingTest {
    @Test
    fun `a pick survives storage`() {
        val reading = "12*mile^1*hour^-1"
        val pick = PickedReading.of(Span(2, 4), reading)
        val restored = PickedReading.decoded(pick.encoded())
        assertEquals(pick, restored)
        assertEquals(reading, restored?.reading)
    }

    @Test
    fun `a picked place survives storage`() {
        val reading = "@Birmingham, Alabama"
        val pick = PickedReading.of(Span(7, 17), reading, isDefault = true)
        assertEquals(pick, PickedReading.decoded(pick.encoded()))
        assertEquals(reading, pick.reading)
    }

    @Test
    fun `a picked meaning that does not denote a unit survives storage`() {
        val reading = "~mil=1000"
        val pick = PickedReading.of(Span(2, 5), reading)
        assertEquals(pick, PickedReading.decoded(pick.encoded()))
        assertEquals(reading, pick.reading)
    }

    @Test
    fun `an unreadable pick is ignored`() {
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
        assertEquals("2:4:1*ounce^1:default", pick.encoded())
    }
}
