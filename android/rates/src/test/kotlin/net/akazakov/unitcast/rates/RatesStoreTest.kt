package net.akazakov.unitcast.rates

import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.math.BigDecimal
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.URI
import java.time.LocalDate
import java.util.Currency
import java.util.Locale
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

/** Long enough for the server while other tests use all CPUs. One test waits for it. */
private const val TIMEOUT = 2_000

/** The date of the rates in the app. */
private val snapshotDate = LocalDate.of(2026, 12, 29)
private val tomorrow = snapshotDate.plusDays(1)

/** Runs against a server on this machine. */
class RatesStoreTest {
    @TempDir
    lateinit var directory: File

    private val cache get() = File(directory, "folder/rates.json")
    private val requests = CopyOnWriteArrayList<String>()
    private val threads = Executors.newCachedThreadPool()
    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        executor = threads
        start()
    }

    @AfterEach
    fun stop() {
        server.stop(0)
        threads.shutdownNow()
    }

    @Test
    fun `the first launch without a network has the rates of the app`() {
        val rates = store().current()

        assertEquals(snapshotDate, rates.date)
        assertEquals(BigDecimal("0.93757826"), rates.perDollar("EUR"))
    }

    @Test
    fun `the rates of the app have the currency of every country, also old ones that Android may still name`() {
        val rates = store().current()
        val current = Locale.getISOCountries()
            .mapNotNull { Currency.getInstance(Locale.Builder().setRegion(it).build())?.currencyCode }
        val old = listOf("ANG", "BGN", "BYR", "HRK", "MRO", "SLL", "STD", "VEF", "ZWL")

        assertEquals(emptyList<String>(), (current + old).filter { rates.perDollar(it) == null })
    }

    @Test
    fun `new rates are used at once and after a restart`() {
        serve("/first", ratesFile("$tomorrow", euros = "0.5"))
        val store = store()

        assertEquals(RefreshResult.Updated, store.refresh(tomorrow))
        assertEquals(BigDecimal("0.5"), store.current().perDollar("EUR"))
        assertEquals(BigDecimal("0.5"), store().current().perDollar("EUR"))
        assertEquals(tomorrow, store().current().date)
        assertEquals(listOf("/first"), requests)
        assertEquals(listOf(cache.name), cache.parentFile.list()?.toList())
    }

    @Test
    fun `the user can ask for the rates of today again, whose values may have changed`() {
        serve("/first", ratesFile("$snapshotDate", euros = "0.5"))
        val store = store()

        assertEquals(RefreshResult.Updated, store.update())
        assertEquals(BigDecimal("0.5"), store.current().perDollar("EUR"))
        assertEquals(BigDecimal("0.5"), store().current().perDollar("EUR"))
        assertEquals(RefreshResult.Fresh, store.update())
        assertEquals(listOf("/first", "/first"), requests)

        server.removeContext("/first")
        assertEquals(RefreshResult.Offline, store.update())
        serve("/first", ratesFile("$snapshotDate", euros = "0.50"))
        assertEquals(RefreshResult.Fresh, store.update())
        server.removeContext("/first")
        serve("/first", ratesFile("2020-01-01"))
        assertEquals(RefreshResult.Fresh, store.update())
        assertEquals(snapshotDate, store.current().date)
    }

    @Test
    fun `there is no request while the rates are from today`() {
        serve("/first", ratesFile("$tomorrow"))

        assertEquals(RefreshResult.Fresh, store().refresh(snapshotDate))
        assertEquals(emptyList<String>(), requests)
    }

    @Test
    fun `the second source helps after an error, a timeout and nonsense`() {
        serve("/second", ratesFile("$tomorrow"))
        val failures =
            mapOf<String, () -> Unit>(
                "error" to { serve("/first", ratesFile("$tomorrow"), status = 500) },
                "timeout" to { serve("/first", ratesFile("$tomorrow"), delay = 5L * TIMEOUT) },
                "nonsense" to { serve("/first", "<html>") },
                "too long" to { serve("/first", ratesFile("$tomorrow") + " ".repeat(1_100_000)) },
            )

        failures.forEach { (name, prepare) ->
            prepare()
            requests.clear()
            assertEquals(RefreshResult.Updated, store().refresh(tomorrow), name)
            assertEquals(listOf("/first", "/second"), requests, name)
            server.removeContext("/first")
            cache.delete()
        }
    }

    @Test
    fun `without a network the last download stays`() {
        serve("/first", ratesFile("$tomorrow", euros = "0.5"))
        store().refresh(tomorrow)
        server.removeContext("/first")
        val store = store()

        assertEquals(RefreshResult.Offline, store.refresh(tomorrow.plusDays(1)))
        assertEquals(BigDecimal("0.5"), store.current().perDollar("EUR"))
        assertEquals(tomorrow, store.current().date)
    }

    @Test
    fun `older rates do not replace newer ones`() {
        serve("/first", ratesFile("2020-01-01", euros = "0.5"))
        val store = store()

        assertEquals(RefreshResult.Offline, store.refresh(tomorrow))
        assertEquals(snapshotDate, store.current().date)
        assertTrue(!cache.exists())
    }

    @Test
    fun `a source without anything newer is not an error`() {
        serve("/first", ratesFile("$snapshotDate", euros = "0.5"))

        assertEquals(RefreshResult.Fresh, store().refresh(tomorrow))
    }

    @Test
    fun `a broken or outdated cache does not hide the rates of the app`() {
        cache.parentFile.mkdirs()

        listOf("{\"date\":", ratesFile("2020-01-01")).forEach { text ->
            cache.writeText(text)
            assertEquals(snapshotDate, store().current().date)
        }
    }

    private fun store(): RatesStore {
        val address = "http://${server.address.address.hostAddress}:${server.address.port}"
        return RatesStore(cache, listOf(URI("$address/first"), URI("$address/second")), TIMEOUT)
    }

    private fun serve(path: String, body: String, status: Int = 200, delay: Long = 0) {
        server.createContext(path) { exchange ->
            requests += path
            Thread.sleep(delay)
            val bytes = body.toByteArray()
            exchange.sendResponseHeaders(status, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
    }
}
