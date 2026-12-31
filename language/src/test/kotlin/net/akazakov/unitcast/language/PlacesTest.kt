package net.akazakov.unitcast.language

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.ZoneId

/** Checks the data file as a whole; WorldZonesTest and the corpus check what individual names mean. */
class PlacesTest {
    private val places = Places.all().toList()

    @Test
    fun `the names are sorted and written as they are looked up`() {
        assertTrue(places.size > 9_000) { "only ${places.size} places" }
        assertEquals(places.map { it.key }.sorted(), places.map { it.key })
        assertEquals(emptyList<String>(), places.map { it.key }.filter { keyOf(it) != it })
    }

    @Test
    fun `every name is found, and what the parsed line shows means the same clock`() {
        val lost = places.map { it.key }.distinct().filter { find(it)?.key != it }
        val changed = places.filter { place ->
            val shown = WorldZones.meaningsOf(place.shownName).firstOrNull()
            shown?.let { clockOf(it.id) } != clockOf(ZoneId.of(place.zone))
        }

        assertEquals(emptyList<String>(), lost)
        assertEquals(emptyList<String>(), changed.map { "${it.key}: ${it.shownName}, ${it.zone}" })
    }

    @Test
    fun `every name in another language means the place that it was written for`() {
        val changed = languageCodes.flatMap { code ->
            val places = Language(code).places
            LanguageFiles(code).lines("places.txt").map { it.split('|') }.flatMap { names ->
                val clock = clockOf(names[0])
                names.drop(1).filter { clock != null && clockOf(places.englishNameOf(it).orEmpty()) != clock }
                    .map { "$code: $it, ${names[0]}" }
            }
        }

        assertEquals(emptyList<String>(), changed)
    }

    @Test
    fun `no place has the name of a word of the language`() {
        val words = with(LanguageSet(listOf("en"), shown = "en").languages.single()) {
            roles.map { it.phrase } + operators.map { it.phrase } + functions.map { it.phrase } +
                numberWords.map { it.text } + calendar.months.keys + calendar.weekdays.keys
        }

        assertEquals(emptySet<String>(), words.map(::keyOf).toSet() intersect places.map { it.key }.toSet())
    }

    @Test
    fun `accents, dots, hyphens and the spelling of saint do not matter`() {
        val spellings = listOf("St. John's", "Saint Johns", "st john’s", "Port-au-Prince", "port au prince", "Tromsø")

        assertEquals(
            listOf("st johns", "st johns", "st johns", "port au prince", "port au prince", "tromso"),
            spellings.map(::keyOf),
        )
    }

    @Test
    fun `a sign after a name does not belong to it`() {
        val phrases = listOf("London - Ontario", "London-", "London,", "London'")

        assertEquals(emptyList<String>(), phrases.filter { find(it) != null })
    }

    @Test
    fun `the abbreviation of a state that is also a word needs capitals or a comma`() {
        assertEquals("Columbus, Indiana", find("Columbus IN")?.shownName)
        assertEquals("Columbus, Indiana", find("columbus, in")?.shownName)
        assertNull(find("columbus in"))
        assertEquals("Portland, Maine", find("portland me")?.shownName)
    }

    private fun find(phrase: String): Places.Meaning? = Places.find(phrase).firstOrNull()

    private fun clockOf(name: String) = WorldZones.meaningsOf(name).firstOrNull()?.let { clockOf(it.id) }

    /** What the zone shows in winter and in summer; many zones only differ in the past. */
    private fun clockOf(zone: ZoneId) = listOf("2027-01-01T00:00:00Z", "2027-07-01T00:00:00Z").map {
        zone.rules.getOffset(Instant.parse(it))
    }
}
