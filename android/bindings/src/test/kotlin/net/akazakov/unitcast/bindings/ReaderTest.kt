package net.akazakov.unitcast.bindings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.io.File

class ReaderTest {
    @Test
    fun installedScoresKeepTheirOrderAndTimestamps() {
        val stored = "2.0\t0\tfirst\n1.0\t0\tsecond"
        val week = 604_800_000L
        assertEquals(listOf("first", "second"), rankedScores(stored, week).map { it.key })
        assertEquals(1.0, rankedScores(stored, week).first().score)
        assertEquals(
            "1.5\t604800000\tsecond\n2.0\t0\tfirst",
            updateScores(stored, listOf("second"), emptyList(), week),
        )
    }

    private val feed = File(System.getProperty("unitcast.rates")).readText()

    private fun context(picks: List<String> = emptyList()) = Context(
        1_798_608_960_000,
        "America/Los_Angeles",
        "US",
        ".",
        ",",
        Order.MONTH_FIRST,
        false,
        false,
        feed,
        picks,
        "",
        "",
        emptyList(),
        24,
    )

    @Test
    fun `menus and picks survive a native round trip`() {
        checkNotNull(reader(listOf("en"), "en", null)).use { engine ->
            val first = engine.answer("8 oz", context())
            val menu = first.menus.single()
            val other = menu.options.first { it.reading != menu.selected }.reading
            val pick = "${menu.span.start}:${menu.span.end}:$other"
            val chosen = engine.answer("8 oz", context(listOf(pick)))
            assertNotEquals(first.parsed?.text, chosen.parsed?.text)
            assertEquals(other, chosen.menus.single().selected)
            assertEquals(pick, chosen.record?.entry?.substringAfterLast('\t'))
        }
    }

    @Test
    fun `unicode spans and decimal copies reach the host`() {
        checkNotNull(reader(listOf("en"), "en", null)).use { engine ->
            assertEquals(Span(3, 5), engine.answer("10 🪐", context()).error?.span)
            val converted = engine.answer("5 km in m", context())
            assertEquals("5000", converted.answers.first().copies.first().text)
        }
    }
}
