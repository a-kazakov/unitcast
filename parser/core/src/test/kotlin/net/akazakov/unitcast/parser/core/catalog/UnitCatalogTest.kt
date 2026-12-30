package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.blip
import net.akazakov.unitcast.parser.core.lapse
import net.akazakov.unitcast.parser.core.whirl
import net.akazakov.unitcast.parser.core.zork
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UnitCatalogTest {
    private val fullNames =
        listOf(blip, zork, whirl).flatMap { listOf(spelling(it.one, it), spelling(it.many, it)) }

    @Test
    fun `exact spellings come before those in another case`() {
        val catalog = catalogOf(spelling("Bz", blip), spelling("bz", zork))

        assertEquals(listOf(blip, zork), catalog.unitsOf("Bz"))
        assertEquals(listOf(zork, blip), catalog.unitsOf("bz"))
        assertEquals(listOf(blip, zork), catalog.unitsOf("BZ"))
    }

    @Test
    fun `a case-sensitive word in the wrong case is the last resort`() {
        val catalog = catalogOf(
            sensitive("Qv", blip),
            sensitive("Q", blip),
            spelling("qw", zork),
            sensitive("QW", blip),
        )

        assertEquals(listOf(blip), catalog.unitsOf("qv"))
        assertEquals(listOf(zork), catalog.unitsOf("Qw"))
        // One letter is too little to guess from.
        assertEquals(emptyList<CatalogUnit>(), catalog.unitsOf("q"))
    }

    @Test
    fun `spellings of the region come first and those of other regions last`() {
        val catalog =
            catalogOf(
                UnitSpelling("wum", UnitReading(blip), regions = setOf("WW")),
                spelling("wum", zork),
                UnitSpelling("wum", UnitReading(whirl), regions = setOf("XX")),
            )

        assertEquals(listOf(whirl, zork, blip), catalog.unitsOf("wum", "XX"))
        assertEquals(listOf(blip, zork, whirl), catalog.unitsOf("wum", "WW"))
        assertEquals(listOf(zork, blip, whirl), catalog.unitsOf("wum", "YY"))

        val preference = mapOf(UnitReading(whirl) to 0, UnitReading(blip) to 1)
        val preferred = catalog.find("wum", "YY", preference).map { it.reading.factors.single().unit }
        assertEquals(listOf(zork, whirl, blip), preferred, "a preference is weaker than the region")
    }

    @Test
    fun `signs and spaces with several encodings are the same`() {
        val catalog = catalogOf(spelling("blip·zork", blip), spelling("great  zork", zork))

        assertEquals(listOf(blip), catalog.unitsOf("blip*zork"))
        assertEquals(listOf(zork), catalog.unitsOf("great zork"))
    }

    @Test
    fun `a full name has to mean its unit first`() {
        assertThrows<IllegalArgumentException> { UnitCatalog(emptyList(), lapse, whirl) }
        assertThrows<IllegalArgumentException> {
            UnitCatalog(listOf(spelling("blip", zork)) + fullNames, lapse, whirl)
        }
        assertThrows<IllegalArgumentException> {
            catalogOf(UnitSpelling("blip", UnitReading(zork), regions = setOf("XX")))
        }
        assertEquals(listOf(blip, zork), catalogOf(spelling("blip", zork)).unitsOf("blip"))
    }

    @Test
    fun `a reading is a product of powers`() {
        assertThrows<IllegalArgumentException> { UnitReading(emptyList()) }
        assertThrows<IllegalArgumentException> { TemplateFactor(blip, 0) }
    }

    private fun spelling(text: String, unit: CatalogUnit) = UnitSpelling(text, UnitReading(unit))

    private fun sensitive(text: String, unit: CatalogUnit) = UnitSpelling(text, UnitReading(unit), caseSensitive = true)

    private fun catalogOf(vararg spellings: UnitSpelling) = UnitCatalog(fullNames + spellings, lapse, whirl)

    private fun UnitCatalog.unitsOf(phrase: String, region: String? = null): List<CatalogUnit> =
        find(phrase, region).map { it.reading.factors.single().unit }
}
