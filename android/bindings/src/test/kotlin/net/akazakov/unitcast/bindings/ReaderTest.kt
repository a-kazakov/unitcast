package net.akazakov.unitcast.bindings

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Test
import java.io.File

class ReaderTest {
    @Test
    fun installedScoresKeepTheirOrderAndTimestamps() {
        val stored = listOf("2.0\t0\tfirst", "1.0\t0\tsecond").joinToString("\n")
        val week = 604_800_000L
        assertEquals(listOf("first", "second"), rankedScores(stored, week).map { it.key })
        assertEquals(1.0, rankedScores(stored, week).first().score)
        assertEquals(
            listOf("1.5\t604800000\tsecond", "2.0\t0\tfirst").joinToString("\n"),
            updateScores(stored, listOf("second"), emptyList(), week),
        )
    }

    private val snapshot = checkNotNull(readRates(File(System.getProperty("unitcast.rates")).readText())).snapshot

    private fun context(picks: List<String> = emptyList()) = Context(
        1_798_608_960_000,
        "America/Los_Angeles",
        "US",
        ".",
        ",",
        Order.MONTH_FIRST,
        false,
        false,
        snapshot,
        picks,
        "",
        "",
        emptyList(),
        24,
        null,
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
    fun cancellationDoesNotInvalidateTheNextCalculation() {
        checkNotNull(reader(listOf("en"), "en", null)).use { engine ->
            Cancellation().use { stop ->
                stop.cancel()
                val cancelled = engine.answer("5 km in m", context().copy(cancellation = stop))
                assertEquals(emptyList<Row>(), cancelled.answers)
            }
            val row = engine.answer("1 / 3", context()).answers.first()
            assertEquals("0.3333333333", row.number)
            assertEquals(100, checkNotNull(row.precision).copies().last().digits)
        }
    }

    @Test
    fun `unicode spans and decimal copies reach the host`() {
        checkNotNull(reader(listOf("en"), "en", null)).use { engine ->
            assertEquals(Span(3, 5), engine.answer("10 🪐", context()).error?.span)
            val converted = engine.answer("5 km in m", context())
            assertEquals(AnswerKind.QUANTITY, converted.answers.first().kind)
            assertEquals(CopyWay.NUMBER, converted.answers.first().copies.first().way)
            assertEquals("5000", converted.answers.first().copies.first().text)
        }
    }
}
