package net.akazakov.unitcast.units

import java.math.BigDecimal
import java.time.LocalDate

/** What one US dollar was worth on a [date], by currency code in upper case. */
public class ExchangeRates(public val date: LocalDate, perDollar: Map<String, BigDecimal>) {
    private val unitsPerDollar = perDollar + (BASE_CURRENCY to BigDecimal.ONE)

    init {
        require(unitsPerDollar.values.all { it.signum() > 0 }) { "a rate is not positive" }
    }

    /** Whether nothing has changed: neither the date nor a value, however many zeros it ends with. */
    public fun isSameAs(other: ExchangeRates): Boolean =
        date == other.date && unitsPerDollar.keys == other.unitsPerDollar.keys &&
            unitsPerDollar.all { (code, rate) -> rate.compareTo(other.unitsPerDollar.getValue(code)) == 0 }

    /** The number of units of the currency [code] for one dollar, or `null` if there is no rate. */
    public fun perDollar(code: String): BigDecimal? = unitsPerDollar[code]

    public companion object {
        /** The code of the currency in which all rates are quoted. */
        public const val BASE_CURRENCY: String = "USD"
    }
}
