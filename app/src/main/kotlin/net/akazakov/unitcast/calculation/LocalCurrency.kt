package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.units.ExchangeRates
import java.util.Currency
import java.util.Locale

/** Much less than the 1 of a use, so the first use of another currency is worth more. */
private const val HEAD_START = 0.1

/**
 * The preferred units where the user lives: the currency of the country of [home], if there is one and one of the
 * [rates] is for it.
 */
internal fun localUnits(home: Locale, rates: ExchangeRates): Set<String> =
    setOfNotNull(currencyOf(home)?.takeIf { rates.perDollar(it) != null })

/**
 * These scores, the highest first, with a small head start for the currency of the country of [home]. Nothing changes
 * if there is no country, no currency of it, or none of the [rates] is for it. It does not count as a use and is not
 * stored.
 */
internal fun Map<String, Double>.withLocalCurrency(home: Locale, rates: ExchangeRates): Map<String, Double> {
    val local = localUnits(home, rates).firstOrNull() ?: return this
    return (this + (local to (this[local] ?: 0.0) + HEAD_START)).toList().sortedByDescending { it.second }.toMap()
}

/** Android returns `null` for a country without a currency, and throws if [home] names no country. */
private fun currencyOf(home: Locale): String? = try {
    Currency.getInstance(home)?.currencyCode
} catch (_: IllegalArgumentException) {
    null
}
