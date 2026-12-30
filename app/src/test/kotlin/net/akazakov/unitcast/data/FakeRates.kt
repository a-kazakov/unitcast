package net.akazakov.unitcast.data

import kotlinx.coroutines.flow.MutableStateFlow
import net.akazakov.unitcast.rates.RefreshResult
import net.akazakov.unitcast.units.ExchangeRates
import java.time.LocalDate

/** Needs no network: a refresh only reports [result]. */
internal class FakeRates(private val result: RefreshResult = RefreshResult.Fresh) : Rates {
    override val downloaded = MutableStateFlow<LocalDate?>(null)

    override fun current() = ExchangeRates(LocalDate.of(2026, 12, 29), emptyMap())

    override suspend fun refresh(today: LocalDate) = result
}
