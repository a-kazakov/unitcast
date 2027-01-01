package net.akazakov.unitcast.rates

import net.akazakov.unitcast.bindings.RateSnapshot
import net.akazakov.unitcast.bindings.readRates
import java.math.BigDecimal
import java.time.LocalDate

/** Share a single parsed table across queries and the canonical values for cache comparisons. */
public class ExchangeRates(
    public val date: LocalDate,
    private val values: Map<String, BigDecimal>,
    public val snapshot: RateSnapshot? = null,
) {
    public fun perDollar(code: String): BigDecimal? = values[code]

    internal fun isSameAs(other: ExchangeRates): Boolean = date == other.date && values == other.values
}

/** Only a complete, dated table can replace the offline cache. */
public fun exchangeRatesFrom(json: String): ExchangeRates? {
    val table = readRates(json) ?: return null
    val values = table.values.mapValues { it.value.toBigDecimal() }
    return ExchangeRates(LocalDate.parse(table.date), values, table.snapshot)
}
