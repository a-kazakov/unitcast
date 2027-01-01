package net.akazakov.unitcast.rates

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.math.BigDecimal
import java.time.LocalDate

/** A file with the main currencies at the rate of [euros] and enough others. */
internal fun ratesFile(date: String, euros: String = "0.9"): String {
    val main = """"eur":$euros,"gbp":0.7,"aud":1.5,"jpy":156,"cny":6.7,"chf":0.8,"pi":4"""
    val others = ('a'..'e').flatMap { first -> ('a'..'z').map { second -> "\"x$first$second\":2.5" } }
    return """{"date":"$date","usd":{$main,${others.joinToString(",")}}}"""
}

class RatesTextTest {
    @Test
    fun `rates are read with their date`() {
        val rates = checkNotNull(exchangeRatesFrom(ratesFile("2026-12-29", euros = "9.3e-1")))

        assertEquals(LocalDate.of(2026, 12, 29), rates.date)
        assertEquals(BigDecimal("0.93"), rates.perDollar("EUR"))
        assertEquals(BigDecimal.ONE, rates.perDollar("USD"))
        assertNull(rates.perDollar("PI"))
        assertNull(rates.perDollar("eur"))
    }

    @Test
    fun `an incomplete file is not a file`() {
        val file = ratesFile("2026-12-29")

        assertNotNull(exchangeRatesFrom(file))
        assertNull(exchangeRatesFrom(""))
        assertNull(exchangeRatesFrom("<html>\"usd\"</html>"))
        assertNull(exchangeRatesFrom(file.dropLast(10)))
        assertNull(exchangeRatesFrom(file.replace("gbp", "abc")))
        assertNull(exchangeRatesFrom(file.replace("\"aud\":1.5", "\"aud\":0")))
        assertNull(exchangeRatesFrom(file.replace("2026-12-29", "2026-13-29")))
        assertNull(exchangeRatesFrom("""{"date":"2026-12-29","usd":{"eur":0.9,"jpy":162.7,"gbp":0.7,"cny":6.7}}"""))
    }
}
