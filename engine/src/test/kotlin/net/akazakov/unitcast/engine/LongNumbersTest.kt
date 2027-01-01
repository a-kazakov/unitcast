package net.akazakov.unitcast.engine

import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("1.23456789")))

class LongNumbersTest {
    private val engines = listOf("en", "de").associateWith { Engine(listOf(it, "en").distinct()) }

    private fun answer(query: String, language: String = "en"): ShownAnswer {
        val now = Instant.parse("2026-12-30T05:36:00Z")
        val request = Request(query, localeOf(language), now, ZoneId.of("America/Los_Angeles"), rates, Options(8))
        return (engines.getValue(language).answer(request) as Response.Answered).answers.first()
    }

    /** The copy with all digits, or with a hundred. */
    private fun precise(query: String, language: String = "en"): AnswerCopy? =
        answer(query, language).preciseCopies().lastOrNull()

    /** The copies with more digits than the screen shows, the short one first. */
    private fun preciseTexts(query: String, language: String = "en") =
        answer(query, language).preciseCopies().map { it.text }

    private fun known(): Map<String, String> = checkNotNull(javaClass.getResource("/known-numbers.txt")).readText()
        .lines().filter { it.isNotEmpty() && !it.startsWith("#") }
        .associate { it.substringBeforeLast(" = ") to it.substringAfterLast(" = ") }

    @Test
    fun `a hundred digits are those of another source`() {
        val known = known()
        assertTrue(known.size > 30)
        known.forEach { (query, number) ->
            val copy = checkNotNull(precise(query)) { query }
            assertEquals(0, BigDecimal(number).compareTo(BigDecimal(copy.text)), "$query: ${copy.text}")
            assertEquals(100, copy.digits, query)
            assertEquals(100, BigDecimal(copy.text).precision(), query)
        }
    }

    @Test
    fun `a number that ends has all of its digits and no zeros`() {
        mapOf(
            "1 mile in km" to "1.609344",
            "1234567.891 m in km" to "1234.567891",
            "2^100" to "1.267650600228229401496703205376e30",
            "-12345/2^12" to "-3.013916015625",
            // Its sine has all digits only by rounding.
            "sin(30 deg) * 12345678901234.5678" to "6172839450617.2839",
            "sqrt(2)^2 * 1234567890123.4567" to "2469135780246.9134",
        ).forEach { (query, number) -> assertEquals(number, precise(query)?.text, query) }
        val factorial = precise("100!")!!
        assertEquals(134, factorial.digits)
        val product = (1..100).fold(BigDecimal.ONE) { product, next -> product * BigDecimal(next) }
        assertEquals(0, product.compareTo(BigDecimal(factorial.text)))
    }

    @Test
    fun `before the hundred digits there is a number with ten after the point`() {
        mapOf(
            "sqrt(2)" to "1.4142135624",
            "-sqrt(2)" to "-1.4142135624",
            "10 km in miles" to "6.2137119224",
            "10^6 * sqrt(2)" to "1414213.562373095",
            "10 + 1/10^9 + 1/10^15" to "10.000000001",
            "sqrt(2) * 10^30" to "1.4142135623730950488016887242096980785697e30",
        ).forEach { (query, number) ->
            val texts = preciseTexts(query)
            assertEquals(2, texts.size, query)
            assertEquals(0, BigDecimal(number).compareTo(BigDecimal(texts.first())), "$query: $texts")
            assertTrue(!texts.first().substringBefore('e').endsWith("0"), "$query: $texts")
        }
        assertEquals("-1,4142135624", preciseTexts("-sqrt(2)", "de").first())
        assertEquals(listOf(11, 100), answer("sqrt(2)").preciseCopies().map { it.digits })
    }

    @Test
    fun `it is left out where it would repeat another way or say less than the screen`() {
        // All digits of these are within ten places.
        listOf("1 mile in km", "1234567.891 m in km", "2^100").forEach { assertEquals(1, preciseTexts(it).size, it) }
        // The screen shows the same ten digits.
        listOf("1/3", "cos(30 deg)", "2 + 1/10^11").forEach { assertEquals(1, preciseTexts(it).size, it) }
        // The screen shows more places of these.
        listOf("sqrt(2)/1000", "e^(-50)", "1.602176634e-16 J in kJ").forEach {
            assertEquals(1, preciseTexts(it).size, it)
        }
        // With many digits before the point, the hundred digits end earlier.
        assertEquals(1, preciseTexts("10^95/7").size)
    }

    @Test
    fun `without more digits there is no such way`() {
        val short = listOf("2 + 2", "5000 m in km", "sin(30 deg)", "sin(pi)", "tan(45 deg)", "1/4 in %", "0.1 + 0.2")
        short.forEach { assertNull(precise(it), it) }
    }

    @Test
    fun `only an answer that is one number can have it`() {
        listOf("3 pm Seattle in London", "e^(i)", "1/0", "255/7 in hex", "now in unix", "176 cm in ft+in").forEach {
            assertFalse(answer(it).mayBePrecise, it)
            assertNull(precise(it), it)
        }
        assertTrue(answer("sqrt(2)").mayBePrecise)
        assertEquals("1.609344", precise("1 mile in km")?.text)
    }

    @Test
    fun `digits that cancel out are not lost`() {
        mapOf(
            "sin(1e-500) * 1e500 + 1" to "2",
            "(1 - cos(1e-200)) * 1e400 + 1" to "1.5",
            "ln(1 + 1e-400) * 1e400 + 1" to "2",
            "(sqrt(1 + 1e-400) - 1) * 1e400 + 1" to "1.5",
        ).forEach { (query, number) -> assertEquals(number, precise(query)?.text, query) }
    }

    @Test
    fun `a rounding error does not decide about a jump`() {
        val unsure = "log(16)/log(2)"
        listOf(
            "ceil($unsure)",
            "ceil($unsure) * sqrt(2)",
            "floor($unsure) * sqrt(2)",
            "round($unsure + 1/2) * sqrt(2)",
            "mod($unsure, 2) + sqrt(2)",
            "sign($unsure - 4) + sqrt(2)",
            "ceil(1000 * $unsure) / 7",
        ).forEach { assertNull(precise(it), it) }
        assertEquals("4", answer("floor($unsure)").text)
        assertEquals("0", answer("mod($unsure, 2)").text)
        // Here the exact value is known, or the number is far from the jump.
        val four = precise("4 * sqrt(2)")!!.text
        listOf(
            "ceil(sqrt(2) * sqrt(8)) * sqrt(2)",
            "floor(8/2) * sqrt(2)",
            "round(8 * cos(60 deg)) * sqrt(2)",
            "ceil(sqrt(10)) * sqrt(2)",
            "round(4.2 m) / 1 m * sqrt(2)",
            "round(3.5) * sqrt(2)",
            "(4 + mod(sqrt(2) * sqrt(8), 2)) * sqrt(2)",
            "floor(4 ft) / 1 ft * sqrt(2)",
        ).forEach { assertEquals(four, precise(it)?.text, it) }
    }

    @Test
    fun `neither does it at zero, and a number without rounding or a small one stays what it is`() {
        mapOf(
            "sign(sin(45 deg) - cos(45 deg))" to "0",
            "floor(sin(45 deg) - cos(45 deg))" to "0",
            "sign(log(16)/log(2) - 4)" to "0",
            "sign(e^-50)" to "1",
            "sign(-e^-100)" to "−1",
            "sign(1 - cos(1e-10))" to "1",
            "floor(cos(1e-10))" to "0",
            "ceil(1 + 1e-100)" to "2",
            "ceil(1 + 1e-400)" to "2",
            "ceil((1 + 1e-20)^150)" to "2",
            "ceil(sqrt(4) + 1e-100)" to "3",
            "ceil((1e40)^(1e-20))" to "2",
            "mod(720 deg, 1 turn)" to "0°",
            "mod(400 deg, 1 turn)" to "40°",
        ).forEach { (query, text) ->
            assertEquals(text, answer(query).text, query)
            assertNull(precise(query), query)
        }
        // The rate is the same in every calculation.
        assertEquals(precise("20/3")!!.text, precise("floor(20 USD) / 3")?.text)
    }

    @Test
    fun `a long number that ends is copied to its end`() {
        val two = BigInteger.TWO
        val powers = listOf(
            "2^10001" to two.pow(10001),
            "2^16000" to two.pow(16000),
            "3^10000 + 1" to 3.toBigInteger().pow(10000) + BigInteger.ONE,
        )
        powers.forEach { (query, number) ->
            val copy = precise(query)!!
            assertEquals(0, BigDecimal(number).compareTo(BigDecimal(copy.text)), query)
            assertEquals(BigDecimal(number).stripTrailingZeros().precision(), copy.digits, query)
        }
        assertEquals(0, BigDecimal("1.1").pow(9000).compareTo(BigDecimal(precise("1.1^9000")!!.text)))
        // This one has more than 10,000 digits.
        assertEquals(100, precise("1.5^9999")!!.digits)
    }

    @Test
    fun `a number without more digits has one way to copy, also for a screen reader`() {
        listOf("2 + 2", "log(100)", "sin(30 deg)").forEach { assertFalse(answer(it).hasCopyWays, it) }
        listOf("1/3", "sqrt(2)", "2^200", "5 m").forEach { assertTrue(answer(it).hasCopyWays, it) }
    }

    @Test
    fun `a menu shows the beginning`() {
        val root = precise("sqrt(2)")!!
        assertEquals("1.414213562373095…", root.shown)
        assertEquals("1.414213562373095", root.text.take(root.shown.length - 1))
        assertEquals("1.928749847963917…e-22", precise("e^(-50)")!!.shown)
        // Also before the point, only digits of the number.
        assertEquals("14285714285714285…", precise("10^21/7")!!.shown)
        assertEquals("1234.567891", precise("1234567.891 m in km")!!.shown)
    }

    @Test
    fun `it is a number for other programs in the same locale`() {
        assertEquals("-1,414213562373095…", precise("-sqrt(2)", "de")!!.shown)
        assertEquals("1234,567891", precise("1234567,891 m in km", "de")!!.text)
        assertEquals(AnswerCopy.Way.Precise, precise("-sqrt(2)", "de")!!.way)
    }

    /** The screen rounds the same value. */
    @Test
    fun `it begins like the answer on the screen`() {
        val endless = listOf("sqrt(2)", "10 km in miles", "100 EUR in USD", "1/3 kg in lb", "tan(1)", "1 rad in deg")
        endless.forEach {
            val shown = BigDecimal(answer(it).copies.first().text)
            val error = (BigDecimal(precise(it)!!.text) - shown).abs()
            assertTrue(error <= shown.ulp(), "$it: $shown")
        }
    }
}
