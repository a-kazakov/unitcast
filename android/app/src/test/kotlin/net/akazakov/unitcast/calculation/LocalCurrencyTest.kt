package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.rates.ExchangeRates
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class LocalCurrencyTest {
    @Test
    fun `without a country, a currency or a rate nothing is local`() {
        val rates = ExchangeRates(LocalDate.EPOCH, mapOf("GBP" to BigDecimal.ONE))
        // The second one is Latin America, and the third one Antarctica.
        listOf("en", "es-419", "en-AQ", "en-NZ").map(Locale::forLanguageTag).forEach {
            assertEquals("$it", emptySet<String>(), localUnits(it, rates))
        }
        assertEquals(setOf("GBP"), localUnits(Locale.UK, rates))
    }
}
