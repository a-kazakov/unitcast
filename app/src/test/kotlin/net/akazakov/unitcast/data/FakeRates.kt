package net.akazakov.unitcast.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import net.akazakov.unitcast.rates.RefreshResult
import net.akazakov.unitcast.units.ExchangeRates
import java.time.LocalDate

/** Needs no network: a refresh only reports [result], and an update waits for one in [updates]. */
internal class FakeRates(private val result: RefreshResult = RefreshResult.Fresh) : Rates {
    /** The updates that have been asked for. */
    val updates = Channel<CompletableDeferred<RefreshResult>>(Channel.UNLIMITED)

    override val downloaded = MutableStateFlow<ExchangeRates?>(null)

    override fun current() = downloaded.value ?: ExchangeRates(LocalDate.of(2026, 12, 29), emptyMap())

    override suspend fun refresh(today: LocalDate) = result

    override suspend fun update() = CompletableDeferred<RefreshResult>().also { updates.send(it) }.await()
}
