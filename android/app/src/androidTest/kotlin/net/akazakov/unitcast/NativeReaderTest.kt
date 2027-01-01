package net.akazakov.unitcast

import android.os.Debug
import android.util.Log
import net.akazakov.unitcast.bindings.Context
import net.akazakov.unitcast.bindings.Order
import net.akazakov.unitcast.bindings.readRates
import net.akazakov.unitcast.bindings.reader
import net.akazakov.unitcast.rates.RatesStore
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlin.time.measureTime

class NativeReaderTest {
    @Test
    fun answerFromThePackagedLibrary() {
        val rates = checkNotNull(RatesStore::class.java.getResource("/net/akazakov/unitcast/rates/usd.json"))
        val input = Context(
            1_798_608_960_000,
            "America/Los_Angeles",
            "US",
            ".",
            ",",
            Order.MONTH_FIRST,
            false,
            false,
            checkNotNull(readRates(rates.readText())).snapshot,
            emptyList(),
            "",
            "",
            emptyList(),
            24,
            null,
        )
        val start = System.nanoTime()
        checkNotNull(reader(listOf("en"), "en", null)).use { engine ->
            fun convert() = engine.answer("5 km in m", input).answers.first().copies.first().text
            assertEquals("5000", convert())
            val first = System.nanoTime() - start
            val count = 100
            val total = measureTime {
                repeat(count) { assertEquals("5000", convert()) }
            }
            Log.i("Unitcast", "First answer in ${first / 1000} µs, mean ${total / count}, PSS ${Debug.getPss()} KiB")
        }
    }
}
