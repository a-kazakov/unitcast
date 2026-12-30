package net.akazakov.unitcast.language.english

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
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
        assertNull(EnglishZones.find("Easter"))
        assertNull(EnglishZones.find("Atlantis"))
    }

    @Test
    fun `every phrase names a zone`() {
        assertEquals(emptyList<String>(), EnglishZones.phrases.filter { EnglishZones.find(it) == null })
        assertEquals(emptyList<String>(), EnglishZones.phrases.filter { it != it.lowercase() })
    }

    @Test
    fun `the name of a zone names the same zone again`() {
        val lost = ZoneId.getAvailableZoneIds().map(ZoneId::of).filter { zone ->
            val name = EnglishZones.nameOf(zone)
            val isOffset = name.id is ZoneOffset
            name.id.rules != zone.rules || (!isOffset && EnglishZones.find(name.name) != name)
        }

        assertEquals(emptyList<ZoneId>(), lost)
    }

    @Test
    fun `an offset is a distance from universal time`() {
        assertEquals("UTC+05:30", EnglishZones.nameOf(ZoneOffset.ofHoursMinutes(5, 30)).name)
        assertEquals("UTC-03:00", EnglishZones.nameOf(ZoneOffset.ofHours(-3)).name)
        assertEquals("UTC+00:00", EnglishZones.nameOf(ZoneOffset.UTC).name)
    }

    private fun idOf(phrase: String): String? = EnglishZones.find(phrase)?.id?.id
}
