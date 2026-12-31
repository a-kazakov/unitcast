package net.akazakov.unitcast.calculation

import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import net.akazakov.unitcast.units.ExchangeRates
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
class EngineCalculatorTest {
    @Test
    fun `a button says what its unit is for the current scores`() = runTest {
        var uses = emptyMap<String, Double>()
        val calculator = EngineCalculator(
            backgroundScope,
            activeLanguages = flowOf(listOf("en")),
            shownLanguage = { "en" },
            home = { Locale.US },
            rates = { ExchangeRates(LocalDate.of(2026, 12, 29), emptyMap()) },
            is24Hour = { false },
            favourites = { uses },
            languageScores = { emptyMap() },
        )
        val words = listOf(1.0, 4.0).map { count ->
            uses = mapOf("imperial-gallon" to count, "gallon" to 0.5)
            calculator.calculate("5 ", emptyList()).units?.find { it.key == "gallon" }?.text
        }
        assertEquals(listOf("gal", "US gallons"), words)
    }
}
