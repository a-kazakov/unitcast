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
            UnitData.definitions.map { it.unit }.filter { it == it.usual }
                .groupBy { it.dimension to names.symbolOf(it, anywhere) }.values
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
    fun `the length of a unit is another name for it`() {
        fun spellingsOf(id: String) =
            english.spellings.filter { it.reading.factors.singleOrNull()?.unit == UnitData.unit(id) }.map { it.text }

        assertTrue(spellingsOf("month").containsAll(listOf("month", "30 days", "months (30 days)")))
        assertTrue(spellingsOf("month-31").containsAll(listOf("month", "31 days", "months (31 days)")))
        assertTrue(spellingsOf("month-twelfth").containsAll(listOf("month", "365/12 days", "months (365/12 days)")))
    }

    @Test
    fun `a length is the number that people know, and its value decides about the form of the day`() {
        assertEquals(listOf("30 days", "365.25/12 days", "365.2425/12 days"), lengthsOf("month", "en"))
        assertEquals(listOf("365 días", "365.25 días", "365.2425 días"), lengthsOf("year", "es"))
    }

    @Test
    fun `the Polish day has a form of its own after a fraction`() {
        assertEquals(listOf("365 dni", "365.25 dnia", "365.2425 dnia"), lengthsOf("year", "pl"))
        assertEquals(listOf("30 dni", "365.25/12 dnia", "365.2425/12 dnia"), lengthsOf("month", "pl"))
    }

    @Test
    fun `some compound units have a name`() {
        assertEquals("mph", names.shownAs("mile/hour"))
        assertEquals("US mpg", names.shownAs("mile/gallon"))
        assertEquals("Mbps", names.shownAs("megabit/second"))
        assertNull(names.shownAs("kilometer/hour"))
    }

    @Test
    fun `the lines name units that exist`() {
        val lines = Language("en").unitLines
        val ids = lines.names.map { it.id } + lines.aliases.map { it.id } + lines.firstForms.map { it.key } +
            lines.sets.flatMap { it.ids + it.symbols.keys } + lines.currencies.map { it.code }

        assertEquals(emptyList<String>(), ids - UnitData.definitions.map { it.unit.id }.toSet())
        assertEquals(lines.names.map { it.id }.distinct(), lines.names.map { it.id })
    }

    /** The texts for the usual length of a unit, the Julian one and the average one. */
    private fun lengthsOf(id: String, code: String): List<String> {
        val words = LanguageSet(listOf(code), shown = code).units
        return listOf(id, "$id-julian", "$id-average").map {
            words.lengthOf(
                checkNotNull(UnitData.definitionOf(UnitData.unit(it)).length),
            )
        }
    }

    private fun nameAfter(unit: CatalogUnit, number: String) = names.nameOf(unit, UnitPlace.After(BigDecimal(number)))
}
