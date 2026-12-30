package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.blip
import net.akazakov.unitcast.parser.core.catalog.UnitSpelling.Standing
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
    fun `a case-sensitive word in the wrong case goes last`() {
        val catalog = catalogOf(
            sensitive("Qv", blip),
            sensitive("Q", blip),
            sensitive("Q/", blip),
            spelling("qw", zork),
            sensitive("QW", blip),
        )

        assertEquals(listOf(blip), catalog.unitsOf("qv"))
        assertEquals(listOf(zork, blip), catalog.unitsOf("Qw"))
        assertEquals(listOf(blip, zork), catalog.unitsOf("QW"))
        assertEquals(listOf(blip), catalog.unitsOf("q"))
        // A letter and a sign may be the beginning of something else.
        assertEquals(emptyList<CatalogUnit>(), catalog.unitsOf("q/"))
    }

    @Test
    fun `rare and secondary meanings rank behind the usual ones`() {
        val catalog = catalogOf(
            sensitive("QW", blip, Standing.Rare),
            sensitive("qw", zork),
            sensitive("qV", blip, Standing.Rare),
            sensitive("Vv", blip, Standing.Second),
            sensitive("Vv", zork),
        )

        assertEquals(listOf(blip, zork), catalog.unitsOf("QW"))
        assertEquals(listOf(zork), catalog.unitsOf("qw"))
        assertEquals(listOf(zork), catalog.unitsOf("Qw"))
        assertEquals(listOf(blip), catalog.unitsOf("QV"), "there is no other meaning")
        val preferred = catalog.find("Vv", region = null, mapOf(UnitReading(blip) to 0))
        assertEquals(listOf(UnitReading(zork), UnitReading(blip)), preferred.map { it.reading })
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

        val preference = mapOf<Reading, Int>(UnitReading(whirl) to 0, UnitReading(blip) to 1)
        val preferred = catalog.find("wum", "YY", preference).map { it.reading.factors.single().unit }
        assertEquals(listOf(whirl, blip, zork), preferred, "a preference is stronger than the region")
    }

    @Test
    fun `signs and spaces with several encodings are the same`() {
        val catalog = catalogOf(spelling("blip·zork", blip), spelling("great  zork", zork))

        assertEquals(listOf(blip), catalog.unitsOf("blip*zork"))
        assertEquals(listOf(zork), catalog.unitsOf("great zork"))
    }

    @Test
    fun `a full name has to mean its unit first`() {
        assertThrows<IllegalArgumentException> { UnitCatalog(emptyList(), zork, angles) }
        assertThrows<IllegalArgumentException> {
            UnitCatalog(listOf(spelling("blip", zork)) + fullNames, zork, angles)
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

    @Test
    fun `the unit of pi is one of the units of angles`() {
        assertThrows<IllegalArgumentException> { AngleUnits(listOf(whirl), circular = zork) }
    }

    private val angles get() = AngleUnits(listOf(whirl), circular = whirl)

    private fun spelling(text: String, unit: CatalogUnit) = UnitSpelling(text, UnitReading(unit))

    private fun sensitive(text: String, unit: CatalogUnit, standing: Standing = Standing.Usual) =
        UnitSpelling(text, UnitReading(unit), caseSensitive = true, standing = standing)

    private fun catalogOf(vararg spellings: UnitSpelling) = UnitCatalog(fullNames + spellings, zork, angles)

    private fun UnitCatalog.unitsOf(phrase: String, region: String? = null): List<CatalogUnit> =
        find(phrase, region).map { it.reading.factors.single().unit }
}
