package net.akazakov.unitcast.rates

import net.akazakov.unitcast.units.ExchangeRates
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.time.LocalDate

/**
 * The two addresses of https://github.com/fawazahmed0/exchange-api. The second one keeps `@latest` for up to 12 hours,
 * so it is only the fallback.
 */
internal val defaultRateSources: List<URI> =
    listOf(
        URI("https://latest.currency-api.pages.dev/v1/currencies/usd.min.json"),
        URI("https://cdn.jsdelivr.net/npm/@fawazahmed0/currency-api@latest/v1/currencies/usd.min.json"),
    )

private const val TIMEOUT_MILLISECONDS = 10_000
private const val SNAPSHOT = "/net/akazakov/unitcast/rates/usd.json"

/**
 * The newest exchange rates that this device has: those of the last download, or the ones that came with the app.
 * A calculation takes [current] and never waits for the network; [refresh] replaces them when it is done.
 */
public class RatesStore internal constructor(
    /** Holds the last download. Only this store may write it. */
    private val cache: File,
    private val sources: List<URI>,
    private val timeout: Int,
) {
    public constructor(cache: File) : this(cache, defaultRateSources, TIMEOUT_MILLISECONDS)

    @Volatile
    private var newest: ExchangeRates? = null

    /** The rates with the date they are from. The first call reads a file, the others only memory. */
    public fun current(): ExchangeRates = newest ?: load().also { newest = it }

    /**
     * Downloads the rates of [today], the date in UTC, unless they are here already. It blocks for up to a minute,
     * so call it off the main thread, at the start of the app and every few hours.
     */
    @Synchronized
    public fun refresh(today: LocalDate): RefreshResult {
        val known = current().date
        if (known >= today) return RefreshResult.Fresh
        val (text, rates) = fetch() ?: (null to null)
        return when {
            text == null || rates == null || rates.date < known -> RefreshResult.Offline
            rates.date == known -> RefreshResult.Fresh
            else -> replace(text, rates)
        }
    }

    /** Downloads the rates even if those of today are here, because their values may have changed. */
    @Synchronized
    public fun update(): RefreshResult {
        val known = current()
        val (text, rates) = fetch() ?: return RefreshResult.Offline
        return if (rates.date < known.date || rates.isSameAs(known)) RefreshResult.Fresh else replace(text, rates)
    }

    private fun replace(text: String, rates: ExchangeRates): RefreshResult {
        newest = rates
        save(text)
        return RefreshResult.Updated
    }

    /** From the first source that has usable rates. */
    private fun fetch(): Pair<String, ExchangeRates>? = sources.firstNotNullOfOrNull(::fetch)

    private fun fetch(source: URI): Pair<String, ExchangeRates>? {
        val text = download(source, timeout)
        val rates = text?.let(::exchangeRatesFrom)
        return if (rates == null) null else text to rates
    }

    private fun load(): ExchangeRates {
        val snapshot = checkNotNull(RatesStore::class.java.getResource(SNAPSHOT)) { "missing $SNAPSHOT" }.readText()
        return listOfNotNull(cached(), exchangeRatesFrom(snapshot)).maxBy { it.date }
    }

    /** What the last download left, or `null` if there was none or its file is broken. */
    private fun cached(): ExchangeRates? = try {
        exchangeRatesFrom(cache.readText())
    } catch (_: IOException) {
        null
    }

    /** Replaces the file in one step, so that it is never half written. If that fails, the next start is offline. */
    private fun save(text: String) {
        try {
            val folder = cache.absoluteFile.parentFile
            folder.mkdirs()
            val draft = File(folder, cache.name + ".new")
            draft.writeText(text)
            Files.move(
                draft.toPath(),
                cache.toPath(),
                StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING,
            )
        } catch (_: IOException) {
            // The rates are in memory, and the next refresh tries again.
        }
    }
}

/** What [RatesStore.refresh] did. */
public enum class RefreshResult {
    /** Nothing: there are no newer rates. */
    Fresh,

    /** There are new rates. */
    Updated,

    /** No source had usable rates, so the old ones stay. */
    Offline,
}
