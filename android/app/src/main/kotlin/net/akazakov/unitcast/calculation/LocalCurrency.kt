package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.rates.ExchangeRates
import java.util.Currency
import java.util.Locale

/**
 * The units that go first where the user lives: the currency of the country of [home], if there is one and one of the
 * [rates] is for it.
 */
internal fun localUnits(home: Locale, rates: ExchangeRates): Set<String> =
    setOfNotNull(currencyOf(home)?.takeIf { rates.perDollar(it) != null })

/** Android returns `null` for a country without a currency, and throws if [home] names no country. */
internal fun currencyOf(home: Locale): String? = try {
    Currency.getInstance(home)?.currencyCode
} catch (_: IllegalArgumentException) {
    null
}
