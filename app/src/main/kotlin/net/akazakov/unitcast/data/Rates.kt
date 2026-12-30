package net.akazakov.unitcast.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.rates.RatesStore
import net.akazakov.unitcast.rates.RefreshResult
import net.akazakov.unitcast.units.ExchangeRates
import java.time.LocalDate

/** Exchange rates for one day. */
interface Rates {
    /** The newest rates on the device. Never waits for the network. */
    fun current(): ExchangeRates

    /** Downloads newer rates if [today], a date in UTC, needs them; returns whether [current] has changed. */
    suspend fun refresh(today: LocalDate): Boolean
}

/** The rates in [store], loaded off the main thread. */
class StoredRates(private val store: RatesStore) : Rates {
    override fun current(): ExchangeRates = store.current()

    override suspend fun refresh(today: LocalDate): Boolean =
        withContext(Dispatchers.IO) { store.refresh(today) == RefreshResult.Updated }
}
