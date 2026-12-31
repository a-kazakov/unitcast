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

    /** The last rates that were downloaded since the start of the process. They are [current]. */
    val downloaded: StateFlow<ExchangeRates?>

    /** Downloads newer rates if [today], a date in UTC, needs them. */
    suspend fun refresh(today: LocalDate): RefreshResult

    /** Downloads the rates now, whatever their date is. */
    suspend fun update(): RefreshResult
}

/** The rates in [store], loaded off the main thread. */
class StoredRates(private val store: RatesStore) : Rates {
    override fun current(): ExchangeRates = store.current()

    override val downloaded: StateFlow<ExchangeRates?>
        field = MutableStateFlow(null)

    override suspend fun refresh(today: LocalDate): RefreshResult = download { store.refresh(today) }

    override suspend fun update(): RefreshResult = download { store.update() }

    private suspend fun download(run: () -> RefreshResult): RefreshResult = withContext(Dispatchers.IO) {
        run().also { if (it == RefreshResult.Updated) downloaded.value = store.current() }
    }
}
