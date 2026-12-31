package net.akazakov.unitcast.corpus

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.language.languageCodes
import net.akazakov.unitcast.language.localeOf
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import java.time.Instant
import java.time.ZoneId

/**
 * Goes through `languages/<code>.txt`: what people type in each language, and the parsed line in English. A target that
 * means several has the unit of its first answer in parentheses, or a time there.
 */
class LanguagesTest {
    private class Row(val query: String, val parsed: String)

    private class Reader(private val code: String, shown: String, vararg others: String) {
        private val engine = Engine(listOf(code) + others, shown)

        fun answer(text: String): Response =
            engine.answer(Request(text, localeOf(code), now, zone, corpusRates, Options(answers = 5)))

        fun parsed(text: String): String = when (val response = answer(text)) {
            is Response.Answered -> response.parsed.text + firstTargetOf(response)
            is Response.NotComputable -> response.error.reason.toString()
            is Response.NotUnderstood -> response.error.reason.toString()
        }

        private fun firstTargetOf(response: Response.Answered): String {
            val isOpen = arrows.any { it in response.parsed.text } && response.answers.size > 1
            val first = response.answers.first()
            return if (isOpen) " (${first.unit.ifEmpty { first.text }})" else ""
        }
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `the queries mean what the file says`(code: String) {
        val rows = rowsOf(code)
        val reader = Reader(code, shown = "en")

        assertEquals(
            rows.joinToString("\n") { "${it.query} | ${it.parsed}" },
            rows.joinToString("\n") { "${it.query} | ${reader.parsed(it.query)}" },
        )
        assertTrue(rows.size >= 25) { "only ${rows.size} queries" }
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `the parsed line and the answers can be typed in their own language`(code: String) {
        val own = Reader(code, shown = code)
        val responses = rowsOf(code).map { own.answer(it.query) as Response.Answered }
        val lines = responses.map { it.parsed.text }
        val answers = responses.flatMap { it.answers }.map { it.text }
        fun again(line: String) = (own.answer(line) as? Response.Answered)?.parsed?.text ?: "$line is an error"

        assertEquals(
            lines.joinToString("\n"),
            lines.joinToString("\n") { again(it) },
        )
        assertEquals("", answers.filter { own.answer(it) !is Response.Answered }.distinct().joinToString("\n"))
    }

    @ParameterizedTest
    @MethodSource("languages")
    fun `a usual abbreviation means the same in every language`(code: String) {
        for (reader in listOf(Reader(code, "en"), Reader(code, "en", "en"), Reader("en", "en", code))) {
            assertEquals(
                listOf("20 degrees Celsius", "1 US gallon", "5 galileos"),
                listOf("20 c", "1 gal", "5 Gal").map(reader::parsed),
            )
        }
    }

    @Test
    fun `of two active languages the first one decides a word of both`() {
        assertEquals("5 miles → kilometers", Reader("en", "en", "de").parsed("5 Meilen in km"))
        assertEquals("5 miles → kilometers", Reader("en", "en", "es").parsed("5 millas en km"))
        assertEquals("5 miles → kilometers", Reader("en", "en", "ar").parsed("5 أميال كم كيلومتر"))
        assertEquals("5 miles → kilometers", Reader("en", "en", "ja").parsed("5マイルは何キロ"))
        assertEquals("5,000,000 USD → EUR", Reader("en", "en", "es").parsed("5 mil USD in EUR"))
        assertEquals("5000 USD → EUR", Reader("es", "en", "en").parsed("5 mil USD in EUR"))
        assertEquals("5000 EUR → dólares (USD)", Reader("es", "en", "en").parsed("€ 5 mil en dólares"))
        assertEquals("10 grams", Reader("en", "en", "de").parsed("10 G"))
        assertEquals("10 standard gravities", Reader("de", "en", "en").parsed("10 G"))
    }

    @Test
    fun `the s after km is an hour in Turkish`() {
        assertEquals("1 kilometer/second → meters/second", Reader("en", "en", "tr").parsed("1 km/s in m/s"))
        assertEquals("1 kilometer/hour → meters/second", Reader("tr", "en", "en").parsed("1 km/s in m/s"))
    }

    @Test
    fun `mil is the plural of miles in Polish, not a thousand`() =
        assertEquals("5 miles → kilometers", Reader("pl", "en", "en").parsed("5 mil km"))

    /** Kanji, both kinds of kana, wide, narrow and square signs, and Latin letters. */
    @Test
    fun `Japanese is read in all its ways of writing`() {
        val expected = mapOf(
            "三メートル" to "3 meters",
            "3ﾒｰﾄﾙ" to "3 meters",
            "２０ｋｍをマイルで" to "20 kilometers → miles",
            "5㎞" to "5 kilometers",
            "5㌔" to "5 kilometers",
            "百円" to "100 JPY",
            "500えん" to "500 JPY",
            "￥５００" to "500 JPY",
            "500 yen" to "500 JPY",
        )
        assertEquals(expected, expected.mapValues { (query) -> Reader("ja", "en", "en").parsed(query) })
    }

    @Test
    fun `another language doesn't take any place away from an English name`() {
        fun places(reader: Reader) = (reader.answer("now in London") as Response.Answered).answers.map { it.text }

        assertEquals(places(Reader("en", "en")), places(Reader("en", "en", "ar")))
    }

    private fun rowsOf(code: String): List<Row> = readResource("languages/$code.txt").lines()
        .filter { it.isNotBlank() && !it.startsWith("#") }
        .map { Row(it.substringBefore(" | "), it.substringAfter(" | ")) }

    private companion object {
        val now: Instant = Instant.parse("2026-12-30T18:00:00Z")
        val zone: ZoneId = ZoneId.of("Europe/Luxembourg")
        val arrows = listOf("→", "←")

        /** English has a corpus of its own. */
        @JvmStatic
        fun languages(): List<String> = languageCodes - "en"
    }
}
