package net.akazakov.unitcast.parser.core.catalog

import net.akazakov.unitcast.parser.core.blip
import net.akazakov.unitcast.parser.core.stretch
import net.akazakov.unitcast.parser.core.token.Priorities
import net.akazakov.unitcast.parser.core.whirl
import net.akazakov.unitcast.parser.core.zork
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class UnitCatalogTest {
    private val bloop = CatalogUnit("bloop", stretch, sizeRank = 0)
    private val fullNames =
        listOf(blip, bloop, zork, whirl).flatMap { listOf(name(it.id, it), name(it.id + "s", it)) }

    @Test
    fun `exact spellings go before those in another case`() {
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
    fun `an unlikely meaning goes behind the others until the user has used it often`() {
        val catalog = catalogOf(
            sensitive("QW", blip, isUnlikely = true),
            sensitive("qw", zork),
            sensitive("qV", blip, isUnlikely = true),
            sensitive("Vv", blip, isUnlikely = true),
            sensitive("Vv", zork),
        )

        assertEquals(listOf(blip, zork), catalog.unitsOf("QW"), "the case is that of the query")
        assertEquals(listOf(zork, blip), catalog.unitsOf("qw"))
        assertEquals(listOf(blip), catalog.unitsOf("QV"), "there is no other meaning")
        // The start of the second reading, 1.5, and the uses count a quarter: more than 3 with 10.5 uses.
        assertEquals(listOf(zork, blip), catalog.unitsOf("Vv", uses = mapOf(blip to 10.4)))
        assertEquals(listOf(blip, zork), catalog.unitsOf("Vv", uses = mapOf(blip to 10.6)))
    }

    @Test
    fun `what is local takes the place of the first one that measures the same`() {
        val catalog = catalogOf(
            spelling("wum", whirl),
            spelling("wum", blip),
            UnitSpelling("wum", UnitReading(bloop), regions = setOf("XX")),
        )

        assertEquals(listOf(whirl, bloop, blip), catalog.unitsOf("wum", "XX"))
        assertEquals(listOf(whirl, blip, bloop), catalog.unitsOf("wum", "YY"))
        assertEquals(listOf(whirl, bloop, blip), catalog.unitsOf("wum", "YY", local = setOf(bloop)))
    }

    @Test
    fun `uses are worth as much as the places of the data say`() {
        val catalog = catalogOf(spelling("wum", blip), spelling("wum", zork), spelling("wum", whirl))

        assertEquals(listOf(blip, zork, whirl), catalog.unitsOf("wum", uses = mapOf(zork to 1.4)))
        assertEquals(listOf(zork, blip, whirl), catalog.unitsOf("wum", uses = mapOf(zork to 1.6)))
        assertEquals(listOf(blip, zork, whirl), catalog.unitsOf("wum", uses = mapOf(whirl to 0.4)))
        assertEquals(listOf(blip, whirl, zork), catalog.unitsOf("wum", uses = mapOf(whirl to 0.6)))
        assertEquals(listOf(whirl, blip, zork), catalog.unitsOf("wum", uses = mapOf(whirl to 2.1)))
    }

    @Test
    fun `signs and spaces with several encodings are the same`() {
        val catalog = catalogOf(spelling("blip·zork", blip), spelling("great  zork", zork))

        assertEquals(listOf(blip), catalog.unitsOf("blip*zork"))
        assertEquals(listOf(zork), catalog.unitsOf("great zork"))
    }

    @Test
    fun `a full name is a form like the others`() {
        val catalog = catalogOf(spelling("blip", zork))

        assertEquals(listOf(blip, zork), catalog.unitsOf("blip", uses = mapOf(zork to 1.4)))
        assertEquals(listOf(zork, blip), catalog.unitsOf("blip", uses = mapOf(zork to 1.6)))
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

    private fun name(text: String, unit: CatalogUnit) = UnitSpelling(text, UnitReading(unit), isName = true)

    private fun sensitive(text: String, unit: CatalogUnit, isUnlikely: Boolean = false) =
        UnitSpelling(text, UnitReading(unit), caseSensitive = true, isUnlikely = isUnlikely)

    private fun catalogOf(vararg spellings: UnitSpelling) = UnitCatalog(fullNames + spellings, zork, angles)

    private fun UnitCatalog.unitsOf(
        phrase: String,
        region: String = "",
        uses: Map<CatalogUnit, Double> = emptyMap(),
        local: Set<CatalogUnit> = emptySet(),
    ): List<CatalogUnit> {
        val habits = uses.mapKeys<_, _, Reading> { (unit) -> UnitReading(unit) }
        val priorities = Priorities(emptyList(), region, habits, local = local.map { UnitReading(it) }.toSet())
        return find(phrase, priorities, emptyMap()).map { it.value.reading.factors.single().unit }
    }
}
