package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.parser.core.ParseResult
import net.akazakov.unitcast.parser.core.tree.hasSameMeaningAs
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.ZoneId

/** Wherever the user lives, the parsed line names their zone in words that the parser understands. */
class ZoneRoundTripTest {
    @Test
    fun `the name that the line shows for every place can be parsed`() {
        val names = readResource("net/akazakov/unitcast/language/english/places.txt").lines()
            .mapNotNull { it.split('|').getOrNull(1) }.distinct()
        val failures = names.filter { RealWorld.parse("3 pm $it") !is ParseResult.Success }

        assertTrue(names.size > 7_000) { "only ${names.size} names" }
        assertEquals(emptyList<String>(), failures)
    }

    @Test
    fun `the zone of every user can be printed and parsed`() {
        val failures = ZoneId.getAvailableZoneIds().sorted().mapNotNull { id ->
            val zone = ZoneId.of(id)
            val tree = (RealWorld.parse("3 pm", zone) as ParseResult.Success).tree
            val line = RealWorld.print(tree)
            val again = (RealWorld.parse(line, zone) as? ParseResult.Success)?.tree
            if (again != null && again.hasSameMeaningAs(tree)) null else "$id prints `$line`"
        }

        assertEquals(emptyList<String>(), failures)
    }
}
