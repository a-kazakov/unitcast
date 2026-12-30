package net.akazakov.unitcast.units

import java.math.BigDecimal
import java.time.LocalDate

private const val DOLLAR = "USD"

/** What one US dollar was worth on a [date], by currency code in upper case. */
public class ExchangeRates(public val date: LocalDate, perDollar: Map<String, BigDecimal>) {
    private val unitsPerDollar = perDollar + (DOLLAR to BigDecimal.ONE)

    init {
        require(unitsPerDollar.values.all { it.signum() > 0 }) { "a rate is not positive" }
    }

    /** The number of units of the currency [code] for one dollar, or `null` if there is no rate. */
    public fun perDollar(code: String): BigDecimal? = unitsPerDollar[code]
}
