package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.ui.calculated
import net.akazakov.unitcast.ui.usesOf
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.math.BigDecimal
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class LocalCurrencyTest {
    private fun phone(country: String) = Locale.forLanguageTag("en-$country")

    private fun answered(text: String, home: Locale?, favourites: Map<String, Double> = emptyMap()) =
        calculated(text, favourites = favourites, home = home).response as Response.Answered

    private fun answersTo(text: String, home: Locale?, favourites: Map<String, Double> = emptyMap()) =
        answered(text, home, favourites).answers.map { it.key }

    private fun buttons(home: Locale?, favourites: Map<String, Double> = emptyMap()) =
        calculated("", favourites = favourites, home = home).units?.map { it.key }.orEmpty()

    @Test
    fun `without a history the local currency is the first answer and the first button, and the others stay`() {
        val usual = answersTo("100 usd", home = null)
        listOf("BR" to "BRL", "IN" to "INR", "NO" to "NOK", "ZA" to "ZAR").forEach { (country, currency) ->
            assertEquals(listOf(currency) + usual, answersTo("100 usd", phone(country)))
            assertEquals((listOf(currency) + buttons(home = null)).take(UNITS_SHOWN), buttons(phone(country)))
        }
    }

    @Test
    fun `the first use of another currency is worth more`() {
        assertEquals(listOf("JPY", "KRW"), answersTo("100 usd", phone("KR"), usesOf("JPY")).take(2))
        assertEquals(listOf("JPY", "INR"), buttons(phone("IN"), usesOf("JPY")).take(2))
    }

    @Test
    fun `two uses of the currency that everybody means first are worth more than the country`() {
        fun lineAfter(uses: Double) = answered("\$100 in EUR", Locale.CANADA, mapOf("USD" to uses)).parsed.text
        assertEquals("100 CAD → EUR", lineAfter(uses = 1.0))
        assertEquals("100 USD → EUR", lineAfter(uses = 2.0))
    }

    @Test
    fun `an amount in the local currency has the usual answers`() {
        assertEquals(answersTo("100 pln", home = null), answersTo("100 pln", phone("PL")))
    }

    @Test
    fun `a sign of several currencies means the local one first, and keeps its menu`() {
        fun menuOf(home: Locale?) = answered("\$100", home).alternatives.single().options.map { it.name }
        listOf("SG" to "SGD", "CA" to "CAD", "AU" to "AUD", "US" to "USD").forEach { (country, currency) ->
            val home = Locale.forLanguageTag("en-$country")
            assertEquals("100 $currency", answered("\$100", home).parsed.text)
            assertEquals(listOf(currency) + (menuOf(home = null) - currency), menuOf(home))
        }
    }

    @Test
    fun `without a country, a currency or a rate nothing changes`() {
        val rates = ExchangeRates(LocalDate.EPOCH, mapOf("GBP" to BigDecimal.ONE))
        val scores = usesOf("USD")
        // The second one is Latin America, and the third one Antarctica.
        listOf("en", "es-419", "en-AQ", "en-NZ").map(Locale::forLanguageTag).forEach {
            assertEquals("$it", scores, scores.withLocalCurrency(it, rates))
        }
        assertEquals(listOf("USD", "GBP"), scores.withLocalCurrency(Locale.UK, rates).keys.toList())
    }
}
