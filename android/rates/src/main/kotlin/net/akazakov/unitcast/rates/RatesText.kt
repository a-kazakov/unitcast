package net.akazakov.unitcast.rates

import net.akazakov.unitcast.units.ExchangeRates
import net.akazakov.unitcast.units.UnitData
import java.math.BigDecimal
import java.time.LocalDate
import java.time.format.DateTimeParseException

/** A complete file has hundreds of currencies. */
private const val MIN_RATES = 100

private val base = ExchangeRates.BASE_CURRENCY.lowercase()
private val dateField = Regex(""""date"\s*:\s*"([\d-]+)"""")
private val rateField = Regex(""""([a-z]+)"\s*:\s*([\d.eE+-]+)""")

/** The file also has a token with the code of a number that every query may use. */
private const val MATHEMATICAL_CONSTANT = "pi"

/**
 * Reads a file such as `{"date": "2026-12-29", "usd": {"eur": 0.93757826, ...}}`, or returns `null` if it is not
 * complete. The file is flat and is checked here, so it needs no JSON library.
 */
public fun exchangeRatesFrom(json: String): ExchangeRates? {
    val text = json.trim()
    val date = dateField.find(text)?.let { dateOrNull(it.groupValues[1]) }
    val rates = ratesIn(text.substringAfter("\"$base\"", ""))
    val isComplete = text.startsWith("{") && text.endsWith("}") && rates.size >= MIN_RATES &&
        rates.keys.containsAll(UnitData.mainCurrencies - ExchangeRates.BASE_CURRENCY)
    return if (date == null || !isComplete) null else ExchangeRates(date, rates)
}

private fun ratesIn(fields: String): Map<String, BigDecimal> = rateField.findAll(fields)
    .map { it.groupValues[1] to it.groupValues[2].toBigDecimalOrNull() }
    .mapNotNull { (code, rate) -> if (rate == null || rate.signum() <= 0) null else code to rate }
    .filter { (code, _) -> code != MATHEMATICAL_CONSTANT }
    .associate { (code, rate) -> code.uppercase() to rate }

private fun dateOrNull(text: String): LocalDate? = try {
    LocalDate.parse(text)
} catch (_: DateTimeParseException) {
    null
}
