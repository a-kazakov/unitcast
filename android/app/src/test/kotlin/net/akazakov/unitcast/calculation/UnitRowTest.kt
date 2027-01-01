package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.converter.likelyUnits
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.ui.calculated
import net.akazakov.unitcast.ui.unitsAt
import net.akazakov.unitcast.ui.usesOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Locale

/** What the buttons offer in each state of the text. */
class UnitRowTest {
    private val habits = mapOf("CHF" to 9.0, "nautical-mile" to 8.0)

    private fun after(text: String) = calculated(text, favourites = habits).units?.map { it.key }

    @Test
    fun `where a unit is expected the row has the best units, the same for all digits`() {
        val best = (listOf("CHF", "nautical-mile") + likelyUnits(Locale.US.country)).take(UNITS_SHOWN)
        listOf("", "5", "50", "50.", "50.5", "1,000", "1/2", "5 thousand", "2 + 3", "5 km + 3").forEach {
            assertEquals(it, best, after(it))
        }
    }

    @Test
    fun `a unit moves forward with its uses, as everywhere`() {
        fun first(uses: Double) = unitsAt("", mapOf("meter" to uses)).indexOfFirst { it.key == "meter" }

        // It has the tenth place and starts with 0.3, and the first ones with 3, 1.5 and 1.
        assertEquals(listOf(9, 2, 1, 0), listOf(0.0, 1.0, 1.5, 3.0).map(::first))
    }

    /** The history also has places (`@`) and other words (`~`), and an old one can have units that are gone. */
    @Test
    fun `only units of a history count`() {
        val others = mapOf("@Europe/Paris" to 9.0, "~thousand" to 9.0, "no-unit" to 9.0)
        assertEquals(unitsAt("").map { it.key }, unitsAt("", others).map { it.key })
    }

    @Test
    fun `after an amount the row has the units that it converts to, without its own`() {
        assertEquals(listOf("USD", "EUR", "JPY"), after("50 CHF")?.take(3))
        assertEquals(listOf("CHF", "EUR", "JPY"), after("\$50")?.take(3))
        assertEquals(listOf("nautical-mile", "mile"), after("5 km")?.take(2))
        assertEquals("nautical-mile", after("5 km + 3 mi")?.first())
        // What a new user is offered after 5 cm starts with an inch, not with a mile.
        assertEquals("inch", unitsAt("5 cm").first().key)
        listOf("50 CHF" to "CHF", "5 km + 3 mi" to "kilometer").forEach { (text, own) ->
            assertFalse(text, own in checkNotNull(after(text)))
        }
    }

    @Test
    fun `a set of units has no button`() {
        val liked = usesOf("foot+inch", "foot", "inch", "centimeter")

        assertEquals(listOf("foot", "inch"), calculated("176 cm", favourites = liked).units?.map { it.key }?.take(2))
        assertEquals("foot", calculated("", favourites = liked).units?.first()?.key)
    }

    @Test
    fun `an amount that has none of the known units gets those of its answers`() {
        assertEquals(listOf("pound-force/inch^2", "atmosphere"), after("5 bar")?.take(2))
        listOf("5 GB", "60 mph", "3 h", "200 kWh", "1 acre", "20 °C").forEach {
            assertTrue(it, checkNotNull(after(it)).isNotEmpty())
        }
    }

    @Test
    fun `a unit that would change the calculation is not offered`() {
        listOf("750 ml * 12", "17:00 - 8:20", "10 kg / 4", "5 km + 3 mi").forEach { text ->
            val before = (calculated(text).response as Response.Answered).answers
            unitsAt(text).forEach { unit ->
                val after = calculated("$text ${unit.text}").response as Response.Answered
                // A name of several units has more answers, for the others.
                val answer = after.answers.first()
                assertEquals("$text ${unit.text}", unit.key, answer.key)
                before.find { it.key == unit.key }?.let { assertTrue(answer.text, answer.text.startsWith(it.text)) }
            }
        }
        assertEquals(emptyList<String>(), after("750 ml * 12"))
        assertEquals("nautical-mile", after("2 * 5 km")?.first())
    }

    @Test
    fun `there is nothing to offer after a target or a moment`() {
        listOf("50 CHF in USD", "now").forEach { assertEquals(it, emptyList<String>(), after(it)) }
    }

    @Test
    fun `in the middle of a word the row stays`() {
        listOf("50 kilom", "50 CHF in", "50 CHF +").forEach { assertEquals(it, null, after(it)) }
    }

    @Test
    fun `the region decides what is there before any use`() {
        val american = listOf("USD", "EUR", "mile", "kilometer", "pound", "kilogram", "fahrenheit", "celsius")
        assertEquals(american, likelyUnits(Locale.US.country).take(8))
        // Every one of them can be typed.
        assertEquals(likelyUnits(Locale.US.country), unitsAt("").map { it.key })
        assertEquals("kilometer", likelyUnits(Locale.GERMANY.country)[2])
    }
}
