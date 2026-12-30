package net.akazakov.unitcast.calculation

import android.icu.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class PlaceZonesTest {
    @Test
    fun `Android knows the time zone of every place`() {
        val file = "/net/akazakov/unitcast/language/english/places.txt"
        val lines = checkNotNull(javaClass.getResource(file)).readText().lines().map { it.split('|') }
        val zones = lines.mapNotNull { it.getOrNull(2) }.toSet()

        assertTrue("only ${zones.size} zones", zones.size > 300)
        assertEquals(emptySet<String>(), zones - TimeZone.getAvailableIDs().toSet())
    }
}
