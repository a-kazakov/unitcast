package net.akazakov.unitcast.data

import net.akazakov.unitcast.units.ExchangeRates
import java.time.LocalDate

/** Rates that never change and need no network. */
internal class NoRates : Rates {
    override fun current() = ExchangeRates(LocalDate.of(2026, 12, 29), emptyMap())

    override suspend fun refresh(today: LocalDate) = false
}
