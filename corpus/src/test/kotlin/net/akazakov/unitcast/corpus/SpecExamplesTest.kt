package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Response
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

/** The main examples and some more, as the user reads them. `…` stands for more answers. */
class SpecExamplesTest {
    private val examples =
        """
        100 swiss francs | 115.48 USD · 108.27 EUR · 18,794.16 JPY · 90.41 GBP · 770.74 CNY
        (2.5 USD/h + 20 EUR/mo) per 1 year | 22,159.53 USD · 20,776.30 EUR · …
        (next Friday at 2:15 UTC - now) at (14 USD/h + 2 EUR/day) | 2,996.00 USD · 2,808.99 EUR · …
        240 miles at 60 mph | 4 h · 240 min · …
        100 MB at 1 Mbps | 800 s · 13.33 min · 13m20s · …
        90 min | 1.5 h · 1h30m · 5,400 s · …
        20% off 80 | 64
        5 in in cm | 12.7 cm
        8 oz in liters | 0.24 L
        (20 EUR + 10 usd)/mo over 3 months | 88.13 EUR · 93.99 USD · …
        1000 days in months | 33.33 mo · 32.26 mo · …
        5 miles km | 8.04672 km
        50 CAD USD | 34.80 USD
        176 cm | 5.77 ft · 5 ft 9.29 in · 69.29 in · …
        176 cm to ft+in | 5 ft 9.29 in
        34.12345 deg to deg+m+s | 34° 7′ 24.42″
        5 ft 3 in | 1.6002 m · 5.25 ft · 63 in · 1.75 yd · 160.02 cm
        5 km | 3.11 mi · 5,468.07 yd · 5,000 m · 16,404.2 ft · 16,404 ft 2.39 in
        60 mph | 96.56 km/h · 26.8224 m/s · 52.14 kt · 88 ft/s
        5 km + 3 km | 8 km · 4.97 mi · …
        100 C | 212 °F · 373.15 K
        7 L/100km | 33.6 US mpg · 14.29 km/L
        ${'$'}3.49/gal | 3.27 EUR/US gal · 568.01 JPY/US gal · …
        10 W * 3 h | 30 Wh · 108 kJ · …
        100 GB at 100 Mbps | 2.22 h · 133.33 min · 2h13m20s · 8,000 s · …
        5 people | 5 people
        60 rpm | 1 Hz · 0.001 kHz · …
        10 USD in bitcoin | 0.000204342 BTC
        2^64 | 18,446,744,073,709,551,616
        1/3 | 0.3333333333
        255 in hex | ff
        1 / 8 in percent | 12.5%
        3 pm Tokyo | December 29, 2026, 10:00 pm Pacific · December 30, 2026, 6:00 am UTC · …
        now + 1 hour | December 29, 2026, 10:36 pm Pacific · December 30, 2026, 6:36 am UTC · in 1 h · 1798612560
        January 1 | in 3 days · January 1, 2027 · January 1, 2027, 8:00 am UTC · 1798790400
        in 3 days | January 1, 2027 · January 1, 2027, 8:00 am UTC · 1798790400
        60 rev / 1 min in Hz | 1 Hz
        5 GB at 10 MBps in s | 500 s
        5 GB at 10 mbps in s | 4,000 s
        5 °C/hour * 3 hours | 15 °C · …
        1/8192 in binary | 0.0000000000001
        1 rood | 1,011.71 m² · 1,210 yd² · …
        """.trimIndent().lines().map {
            it.substringBefore(" | ") to it.substringAfter(" | ")
        }

    @Test
    fun `the examples have exactly these answers`() {
        val actual = examples.map { (query, expected) ->
            val answers = (CorpusEngine.answer(query) as Response.Answered).answers.map { it.text }
            val listed = expected.split(" · ") - "…"
            val shown = if (expected.endsWith("…")) answers.take(listed.size) + "…" else answers
            "$query | ${shown.joinToString(" · ")}"
        }

        assertEquals(
            examples.joinToString("\n") { (query, expected) -> "$query | $expected" },
            actual.joinToString("\n"),
        )
    }
}
