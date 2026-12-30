package net.akazakov.unitcast.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.rates.RatesStore
import net.akazakov.unitcast.rates.RefreshResult
import net.akazakov.unitcast.units.ExchangeRates
import java.time.LocalDate

/** Exchange rates for one day. */
interface Rates {
    /** The newest rates on the device. Never waits for the network. */
    fun current(): ExchangeRates

    /** The date of the last rates that were downloaded since the start of the process. Then [current] has changed. */
    val downloaded: StateFlow<LocalDate?>

    /** Downloads newer rates if [today], a date in UTC, needs them. */
    suspend fun refresh(today: LocalDate): RefreshResult
}

/** The rates in [store], loaded off the main thread. */
class StoredRates(private val store: RatesStore) : Rates {
    override fun current(): ExchangeRates = store.current()

    override val downloaded: StateFlow<LocalDate?>
        field = MutableStateFlow(null)

    override suspend fun refresh(today: LocalDate): RefreshResult = withContext(Dispatchers.IO) {
        store.refresh(today).also { if (it == RefreshResult.Updated) downloaded.value = store.current().date }
    }
}
