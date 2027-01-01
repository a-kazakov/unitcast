package net.akazakov.unitcast.rates

import net.akazakov.unitcast.bindings.readRates
import java.math.BigDecimal
import java.time.LocalDate

/** Retain the downloaded bytes for native queries and the canonical values for cache comparisons. */
public class ExchangeRates(
    public val date: LocalDate,
    private val values: Map<String, BigDecimal>,
    public val feed: String = "",
) {
    public fun perDollar(code: String): BigDecimal? = values[code]

    internal fun isSameAs(other: ExchangeRates): Boolean = date == other.date && values == other.values
}

/** Only a complete, dated table can replace the offline cache. */
public fun exchangeRatesFrom(json: String): ExchangeRates? {
    val table = readRates(json) ?: return null
    return ExchangeRates(LocalDate.parse(table.date), table.values.mapValues { it.value.toBigDecimal() }, json)
}
