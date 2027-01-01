package net.akazakov.unitcast.engine

import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.evaluator.EvaluationError
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

private val rates = ExchangeRates(LocalDate.of(2026, 12, 29), mapOf("EUR" to BigDecimal("0.8")))

/** Answers that only say the same thing differently: a day with its name, a number in another notation. */
class WrittenAnswersTest {
    private val engines = listOf("en", "de", "es", "ar", "ko", "ja").associateWith { Engine(listOf(it)) }

    @Test
    fun `a question about a day is answered with its name, and this answer is the same day`() {
        assertEquals(Kind.LocalTime to "Sunday, July 4, 2027", main("what day of the week is July 4 2027"))
        assertEquals(1, answered("what day is today").answers.size)
        assertEquals("July 4, 2027", answered("Sunday, July 4, 2027").parsed.text)
        assertEquals("July 4, 2027 → day of the week", answered("july 4, 2027 day of the week").parsed.text)
    }

    @Test
    fun `each language writes the day of the week on its own side of the date, and reads it there`() {
        val expected = listOf(
            Triple("de", "welcher Wochentag ist der 4. Juli 2027", "Sonntag, 4. Juli 2027"),
            Triple("es", "qué día de la semana es el 4 de julio de 2027", "domingo, 4 de julio de 2027"),
            Triple("ar", "أي يوم يوافق 4 يوليو 2027", "الأحد، 4 يوليو 2027"),
            Triple("ko", "2027년 7월 4일 무슨 요일", "2027년 7월 4일 일요일"),
            Triple("ja", "2027年7月4日は何曜日", "2027年7月4日日曜日"),
        )
        for ((code, query, day) in expected) {
            assertEquals(day, answered(query, code).answers.single().text)
            assertEquals(answered("2027-07-04", code).parsed.text, answered(day, code).parsed.text)
        }
    }

    @Test
    fun `a question with the unit in one word asks for the length of a year`() {
        val expected = listOf(
            Triple("ja", "2028年は何時間", "8,784 時間"),
            Triple("ja", "2028年2月は何分", "41,760 分"),
            Triple("ko", "2028년은 며칠", "366 일"),
        )
        for ((code, query, length) in expected) assertEquals(length, answered(query, code).answers.first().text, query)
    }

    @Test
    fun `the current day is the one in the zone of the question`() {
        assertEquals("Tuesday, December 29, 2026", main("what day is it").second)
        assertEquals("Wednesday, December 30, 2026", main("what day is it in Tokyo").second)
        assertEquals("Wednesday, December 30, 2026", main("what day is it right now in Tokyo").second)
        assertEquals("Thursday, December 31, 2026", main("what day is tomorrow in Tokyo").second)
        assertEquals("2026年12月30日水曜日", answered("東京は今日何曜日", "ja").answers.single().text)
        assertEquals(
            "miércoles, 30 de diciembre de 2026",
            answered("qué día es hoy en Tokio", "es").answers.single().text,
        )
    }

    @Test
    fun `a day in a place that several cities have is given for each of them`() {
        val days = listOf(
            "Wednesday, December 30, 2026 Birmingham, United Kingdom",
            "Tuesday, December 29, 2026 Birmingham, Alabama",
        )
        for (query in listOf("today in Birmingham", "what day is it in Birmingham", "Birmingham today")) {
            assertEquals(days, answered(query).answers.map { it.text }, query)
        }
        for (day in days) answered(day)
    }

    @Test
    fun `tomorrow in each place is the day after today there when the clocks change`() {
        val night = Instant.parse("2027-03-28T00:30:00Z")
        val days = listOf(
            "Monday, March 29, 2027 Birmingham, United Kingdom",
            "Sunday, March 28, 2027 Birmingham, Alabama",
        )
        assertEquals(days, answered("tomorrow in Birmingham", now = night).answers.map { it.text })
    }

    @Test
    fun `a question about the time of today is answered with the time`() {
        for (query in listOf("Tokyo local time today", "what time is it today in Tokyo", "time in Tokyo today")) {
            assertEquals("December 30, 2026, 2:36 pm Tokyo", main(query).second, query)
        }
    }

    @Test
    fun `a number in another notation has only this answer, and some numbers have none`() {
        assertEquals("MCMXCIV", main("1994 in roman numerals").second)
        assertEquals("3/8", main("0.375 as a fraction").second)
        assertEquals("−1/3", main("-1/3 as a fraction").second)
        assertEquals(1, answered("2026 in roman numerals").answers.size)
        listOf("0 in roman numerals", "4000 in roman numerals", "2.5 in roman numerals", "pi as a fraction").forEach {
            val error = (answer(it) as Response.NotComputable).error
            assertEquals(EvaluationError.Reason.OutOfDomain, error.reason, it)
        }
    }

    @Test
    fun `of two targets with several lengths only one has an unusual length`() {
        val lengths = answered("400 days to years+months").answers.map { it.label.substringAfter("(") }

        assertEquals("365 days; 30 days)", lengths.first())
        assertEquals(5, lengths.size)
        assertTrue(lengths.drop(1).all { ("365 days" in it) != (" 30 days" in it) }) { "$lengths" }
    }

    private val evening = Instant.parse("2026-12-30T05:36:00Z")

    private fun main(text: String): Pair<Kind, String> = answered(text).answers.first().let { it.kind to it.text }

    private fun answered(text: String, code: String = "en", now: Instant = evening) =
        answer(text, code, now) as Response.Answered

    private fun answer(text: String, code: String = "en", now: Instant = evening): Response {
        val zone = ZoneId.of("America/Los_Angeles")
        return engines.getValue(code).answer(Request(text, localeOf(code), now, zone, rates, Options(5)))
    }
}
