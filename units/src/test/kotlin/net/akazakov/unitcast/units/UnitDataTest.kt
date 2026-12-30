package net.akazakov.unitcast.units

import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.catalog.Dimension
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.LocalDate

/** Checks the data files as a whole. [KnownFactorsTest] checks the values. */
class UnitDataTest {
    private val definitions = UnitData.definitions
    private val lines = UnitFile(resource("units.txt")).units

    @Test
    fun `every id is used once`() {
        assertEquals(emptyList<String>(), repeated(lines.map { it.id }))
        assertEquals(
            emptyList<String>(),
            repeated(lines.map { it.id } + CurrencyFile(resource("currencies.txt")).codes),
        )
        assertTrue(definitions.size > 900) { "only ${definitions.size} units" }
    }

    @Test
    fun `every unit has a positive size`() {
        assertEquals(emptyList<String>(), definitions.filter { it.scale.factor.sign <= 0 }.map { it.unit.id })
    }

    /** One second squared is missing in the formula of the slug, which has no name for a base unit. */
    @Test
    fun `a factor that refers to other units has the dimension of the unit`() {
        val wrong = lines.filter { line ->
            val dimension = dimensionOfFactor(line.factor)
            dimension != null && dimension != line.dimension
        }

        assertEquals(listOf("slug"), wrong.map { it.id })
    }

    @Test
    fun `an implied rate has the dimension of its unit`() {
        val wrong = definitions.map { it.unit }.filter { unit ->
            unit.rate?.let { it.numerator / it.denominator } ?: unit.dimension != unit.dimension
        }

        assertEquals(emptyList<String>(), wrong.map { it.id })
    }

    @Test
    fun `units of one dimension have different symbols`() {
        val shared = definitions.groupBy { it.unit.dimension to it.symbol.many }.values
            .filter { it.size > 1 }
            .map { units -> units.map { it.unit.id } }

        assertEquals(emptyList<List<String>>(), shared)
    }

    @Test
    fun `units are ranked by size`() {
        fun rank(id: String) = UnitData.unit(id).sizeRank

        assertTrue(rank("inch") < rank("foot"))
        assertTrue(rank("kibibyte") > rank("kilobyte"))
        assertTrue(rank("US-cent") < rank("USD"))
    }

    @Test
    fun `a prefix multiplies the size and completes the symbol`() {
        val kilometer = UnitData.definitionOf(UnitData.unit("kilometer"))
        val kilosmoot = UnitData.definitionOf(UnitData.unit("kilosmoot"))

        assertEquals(Fraction.of(1000), kilometer.scale.factor)
        assertEquals("km", kilometer.symbol.many)
        assertEquals("kilosmoots", kilosmoot.symbol.many)
    }

    @Test
    fun `only units without a prefix have a length in the calendar`() {
        assertEquals(7, UnitData.definitionOf(UnitData.unit("week")).traits.days)
        assertEquals(1200, UnitData.definitionOf(UnitData.unit("century")).traits.months)
        assertNull(UnitData.definitionOf(UnitData.unit("millicentury")).traits.months)
    }

    @Test
    fun `the units of a set have one dimension, go from the largest to the smallest and have a key of their own`() {
        assertTrue(UnitData.sets.size >= 5)
        UnitData.sets.forEach { set ->
            assertEquals(1, set.units.map { it.dimension }.distinct().size, set.key)
            assertEquals(set.units.sortedByDescending { it.sizeRank }, set.units)
            assertTrue(set.units.size > 1 && set.units.map { it.id }.containsAll(set.symbols.keys), set.key)
            assertTrue(definitions.none { it.unit.id == set.key }, set.key)
            // A part of a set belongs to it, but one unit alone does not.
            val units = set.units.map { UnitData.expression(it.id) }
            assertEquals(set, unitSetOf(units.takeLast(2).reversed()))
            assertNull(unitSetOf(units.take(1)))
        }
        assertEquals(UnitData.sets.size, UnitData.sets.distinctBy { it.key }.size)
        assertNull(unitSetOf(listOf("mile", "foot").map(UnitData::expression)))
    }

    @Test
    fun `the average length of a unit is another name for it`() {
        val month = UnitData.unit("month")
        val names = UnitData.spellings.filter { it.reading.factors.singleOrNull()?.unit == month }.map { it.text }

        assertEquals("30.436875", UnitData.definitionOf(month).average?.days?.toPlainString())
        assertEquals("365.2425", UnitData.definitionOf(UnitData.unit("year")).average?.days?.toPlainString())
        assertNull(UnitData.definitionOf(UnitData.unit("week")).average)
        assertTrue(names.containsAll(listOf("30.436875 days", "months (30.436875 days)")), "$names")
    }

    @Test
    fun `keys ignore the order of the factors, and the short names are found by them`() {
        assertEquals("foot*pound-force", UnitData.expression("pound-force*foot").key())
        assertEquals("USD/foot^2/month", UnitData.expression("USD/month/foot^2").key())
        assertEquals("mph", UnitData.shownAs(UnitData.expression("mile/hour")))
        assertEquals("Mbps", UnitData.shownAs(UnitData.expression("megabit/second")))
        assertNull(UnitData.shownAs(UnitData.expression("kilometer/hour")))
    }

    @Test
    fun `every dimension has base units of size 1`() {
        val conversion = Conversion(ExchangeRates(LocalDate.of(2026, 12, 29), emptyMap()))

        definitions.map { it.unit.dimension }.distinct().forEach { dimension ->
            val units = UnitData.baseUnits(dimension)
            assertEquals(dimension, units.dimension())
            assertEquals(Fraction.One, conversion.factorOf(units), units.key())
            assertEquals(Fraction.Zero, conversion.zeroOf(units), units.key())
        }
        assertEquals("kilogram*meter/second^2", UnitData.baseUnits(UnitData.unit("newton").dimension).key())
    }

    /** The dimension of the units in a [factor], or `null` if it has only numbers. */
    private fun dimensionOfFactor(factor: String): Dimension? {
        val ids = lines.associateBy { it.id }
        val units = Regex("([*/]?)([^*/+]+)").findAll(factor.substringBefore('+'))
            .map { it.destructured }
            .mapNotNull { (operator, term) -> ids[term]?.let { operator to it.dimension } }
            .toList()
        return if (units.isEmpty()) {
            null
        } else {
            units.fold(Dimension.None) { product, (operator, dimension) ->
                if (operator == "/") product / dimension else product * dimension
            }
        }
    }

    private fun repeated(ids: List<String>): List<String> =
        ids.groupingBy { it }.eachCount().filterValues { it > 1 }.keys.toList()

    private fun resource(name: String): String =
        checkNotNull(UnitData::class.java.getResource("/net/akazakov/unitcast/units/$name")).readText()
}
