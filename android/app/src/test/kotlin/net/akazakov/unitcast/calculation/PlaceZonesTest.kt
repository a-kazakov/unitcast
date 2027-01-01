package net.akazakov.unitcast.calculation

import android.icu.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class PlaceZonesTest {
    @Test
    fun `Android knows the time zone of every place`() {
        val file = File(System.getProperty("unitcast.languages"), "world-places.txt")
        val lines = file.readLines().map { it.split('|') }
        val zones = lines.mapNotNull { it.getOrNull(2) }.toSet()

        assertTrue("only ${zones.size} zones", zones.size > 300)
        assertEquals(emptySet<String>(), zones - TimeZone.getAvailableIDs().toSet())
    }
}
