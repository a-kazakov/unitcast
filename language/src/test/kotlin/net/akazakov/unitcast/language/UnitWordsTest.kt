package net.akazakov.unitcast.language

import net.akazakov.unitcast.parser.core.catalog.CatalogUnit
import net.akazakov.unitcast.parser.core.language.UnitPlace
import net.akazakov.unitcast.parser.core.language.textOf
import net.akazakov.unitcast.units.UnitData
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

class UnitWordsTest {
    private val english = LanguageSet(listOf("en"), shown = "en")
    private val names = english.units
    private val anywhere = UnitPlace.After(null)

    @Test
    fun `units of one dimension have different symbols`() {
        val shared =
            UnitData.definitions.map { it.unit }.groupBy { it.dimension to names.symbolOf(it, anywhere) }.values
                .filter { it.size > 1 }
                .map { units -> units.map { it.id } }

        assertEquals(emptyList<List<String>>(), shared)
    }

    @Test
    fun `a prefix completes the symbol, or the name if there is no symbol`() {
        assertEquals("km", names.symbolOf(UnitData.unit("kilometer"), anywhere))
        assertEquals("kilosmoots", names.symbolOf(UnitData.unit("kilosmoot"), anywhere))
    }

    @Test
    fun `the number decides about the form`() {
        val mile = UnitData.unit("mile")

        assertEquals(listOf("mile", "miles", "miles"), listOf("1", "1.5", "2").map { nameAfter(mile, it) })
        assertEquals("mile", names.nameOf(mile, UnitPlace.Each))
        assertEquals("100 miles", names.textOf(mile.times(100.toBigInteger()), UnitPlace.Each))
    }

    @Test
    fun `the average length of a unit is another name for it`() {
        val month = UnitData.unit("month")
        val spellings = english.spellings.filter { it.reading.factors.singleOrNull()?.unit == month }.map { it.text }

        assertTrue(spellings.containsAll(listOf("30.436875 days", "months (30.436875 days)")), "$spellings")
    }

    @Test
    fun `some compound units have a name`() {
        assertEquals("mph", names.shownAs("mile/hour"))
        assertEquals("Mbps", names.shownAs("megabit/second"))
        assertNull(names.shownAs("kilometer/hour"))
    }

    @Test
    fun `the lines name units that exist`() {
        val lines = Language("en").unitLines
        val ids = lines.names.map { it.id } + (lines.aliases + lines.firstForms).map { it.id } +
            lines.sets.flatMap { it.ids + it.symbols.keys } + lines.currencies.map { it.code }

        assertEquals(emptyList<String>(), ids - UnitData.definitions.map { it.unit.id }.toSet())
        assertEquals(lines.names.map { it.id }.distinct(), lines.names.map { it.id })
    }

    private fun nameAfter(unit: CatalogUnit, number: String) = names.nameOf(unit, UnitPlace.After(BigDecimal(number)))
}
