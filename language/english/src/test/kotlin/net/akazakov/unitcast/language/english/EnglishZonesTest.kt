package net.akazakov.unitcast.language.english

import net.akazakov.unitcast.parser.core.tree.NamedZone
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId
import java.time.ZoneOffset

class EnglishZonesTest {
    @Test
    fun `ambiguous abbreviations have the meaning of the specification`() {
        assertEquals("Asia/Kolkata", idOf("IST"))
        assertEquals("America/Chicago", idOf("cst"))
        assertEquals("Europe/London", idOf("BST"))
        assertEquals("America/Los_Angeles", idOf("PST"))
    }

    @Test
    fun `a country has the zone of its capital`() {
        assertEquals("America/New_York", idOf("USA"))
        assertEquals("Australia/Sydney", idOf("australia"))
        assertEquals("Asia/Tokyo", idOf("Japan"))
    }

    @Test
    fun `cities come from the time zone database`() {
        assertEquals("America/Argentina/Ushuaia", idOf("Ushuaia"))
        assertEquals("America/Port_of_Spain", idOf("port of spain"))
        assertNull(find("Easter"))
        assertNull(find("Atlantis"))
    }

    @Test
    fun `the parsed line shows the usual name of a place`() {
        val shown = listOf("nyc", "SF", "dc", "KL", "bombay", "Köln", "saint petersburg", "Kiev", "mumbai")
            .associateWith { find(it)?.name }

        assertEquals(
            listOf("New York", "San Francisco", "Washington D.C.", "Kuala Lumpur", "India", "Cologne") +
                listOf("St. Petersburg, Russia", "Kyiv", "India"),
            shown.values.toList(),
        )
    }

    @Test
    fun `a region after the name decides between places`() {
        val shown = listOf("Portland", "Portland Oregon", "Portland Maine", "portland, me", "Portland, Maine, USA")
            .map { find(it)?.name }

        assertEquals(
            listOf("Portland, Oregon", "Portland, Oregon", "Portland, Maine", "Portland, Maine", null),
            shown,
        )
    }

    @Test
    fun `a region with several zones shows which one it means`() {
        assertEquals("US Central", find("Texas")?.name)
        assertEquals("Eastern", find("Florida")?.name)
        assertEquals("California", find("California")?.name)
        assertEquals("Ulaanbaatar", find("Mongolia")?.name)
    }

    @Test
    fun `the first words of a name are a beginning`() {
        assertTrue(listOf("san", "Rio de", "New", "St.").all(EnglishZones::isBeginning))
        assertFalse(listOf("seattle", "atlantis", "").any(EnglishZones::isBeginning))
    }

    @Test
    fun `the name of a zone names the same zone again`() {
        val lost = ZoneId.getAvailableZoneIds().map(ZoneId::of).filter { zone ->
            val name = EnglishZones.nameOf(zone)
            val isOffset = name.id is ZoneOffset
            name.id.rules != zone.rules || (!isOffset && find(name.name)?.id != name.id)
        }

        assertEquals(emptyList<ZoneId>(), lost)
    }

    @Test
    fun `an offset is a distance from universal time`() {
        assertEquals("UTC+05:30", EnglishZones.nameOf(ZoneOffset.ofHoursMinutes(5, 30)).name)
        assertEquals("UTC-03:00", EnglishZones.nameOf(ZoneOffset.ofHours(-3)).name)
        assertEquals("UTC+00:00", EnglishZones.nameOf(ZoneOffset.UTC).name)
    }

    @Test
    fun `the zone of the user has a short name even if other places share it`() {
        val names = listOf("America/Vancouver", "Europe/London", "America/Halifax", "Europe/Lisbon")
            .map { EnglishZones.nameOf(ZoneId.of(it)).name }

        assertEquals(listOf("Vancouver", "London", "Halifax", "Lisbon"), names)
    }

    private fun find(phrase: String): NamedZone? = EnglishZones.meaningsOf(phrase).firstOrNull()

    private fun idOf(phrase: String): String? = find(phrase)?.id?.id
}
