package net.akazakov.unitcast.bindings

import com.google.gson.GsonBuilder
import com.google.gson.JsonElement
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.google.gson.JsonPrimitive
import com.google.gson.JsonSerializer
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import java.io.File
import java.time.Instant
import java.util.Currency
import java.util.Locale

private val now = Instant.parse("2026-12-30T05:36:00Z").toEpochMilli()

/** A single screen request. The test device uses Latin digits and a fixed Pacific clock. */
private class ScreenQuery {
    val text: String = ""
    val language: String = "en"
    val active: List<String>? = null
    val region: String? = null
    val hour24: Boolean = false
    val picks: List<String> = emptyList()
    val favourites: Map<String, Double> = emptyMap()
    val spoken: Map<String, Double> = emptyMap()

    val languages: List<String> get() = active ?: listOf(language)

    fun key() = listOfNotNull(
        text,
        picks,
        favourites.toSortedMap(),
        hour24,
        language,
        languages,
        spoken.toSortedMap(),
        region,
    ).joinToString("|")

    fun context(rates: RateSnapshot): Context {
        val (country, decimal, order) = when (language) {
            "en" -> Triple("US", ".", Order.MONTH_FIRST)
            "ar", "hi" -> Triple("EG", ".", Order.DAY_FIRST)
            "ja", "ko" -> Triple("JP", ".", Order.YEAR_FIRST)
            "he" -> Triple("IL", ".", Order.DAY_FIRST)
            else -> Triple("DE", ",", Order.DAY_FIRST)
        }
        val local = region?.let { Currency.getInstance(Locale.Builder().setRegion(it).build()).currencyCode }
        return Context(
            now,
            "America/Los_Angeles",
            region ?: country,
            decimal,
            if (decimal == ".") "," else ".",
            order,
            hour24,
            false,
            rates,
            picks,
            favourites.encoded(),
            spoken.encoded(),
            listOfNotNull(local),
            24,
            null,
        )
    }

    private fun Map<String, Double>.encoded() = entries.joinToString("\n") { (key, score) -> "$score\t$now\t$key" }
}

/**
 * Run on the host, never in the screen suite. Regenerate with
 * `./gradlew :bindings:test -PupdateSamples` from android/.
 */
class ScreenSamplesTest {
    private val gson = GsonBuilder()
        .disableHtmlEscaping()
        .registerTypeAdapter(
            Precision::class.java,
            JsonSerializer<Precision> { value, _, context -> value.use { context.serialize(it.copies()) } },
        )
        .create()

    private fun resource(name: String) = checkNotNull(javaClass.getResourceAsStream("/$name"))
        .bufferedReader().use { it.readText() }

    private fun snapshot(output: Output): JsonObject {
        // Native handles cannot be kept in a fixture. Capture the result of opening each copy menu instead.
        val result = gson.toJsonTree(output.copy(record = null)).asJsonObject
        for (row in result.getAsJsonArray("answers")) {
            val answer = row.asJsonObject
            answer.add("precise", answer.remove("precision") ?: com.google.gson.JsonArray())
        }
        return result
    }

    @Test
    fun everyScreenSampleComesFromTheEngine() {
        val file = File(System.getProperty("unitcast.samples"))
        val queries = resource("screen-queries.jsonl").lineSequence()
            .filter(String::isNotBlank)
            .map { gson.fromJson(it, ScreenQuery::class.java) }
            .groupBy { it.languages to it.language }
        val samples = sortedMapOf<String, JsonObject>()
        checkNotNull(readRates(resource("screen-rates.json"))).snapshot.use { rates ->
            for ((settings, rows) in queries) {
                checkNotNull(reader(settings.first, settings.second, null)).use { engine ->
                    for (query in rows) {
                        val output = engine.answer(query.text, query.context(rates))
                        check(samples.put(query.key(), snapshot(output)) == null) { "Repeated request ${query.key()}" }
                    }
                }
            }
        }
        assertSamples(samples, file)
    }

    /** The lines that an empty field shows in the screenshots. */
    @Test
    fun everyScreenExampleHasTheSymbolsOfTheEngine() {
        val samples = sortedMapOf<String, JsonElement>()
        checkNotNull(readRates(resource("screen-rates.json"))).snapshot.use { rates ->
            resource("screen-symbols.jsonl").lineSequence().filter(String::isNotBlank)
                .map { gson.fromJson(it, ScreenQuery::class.java) }
                .groupBy { it.language }
                .forEach { (language, rows) ->
                    checkNotNull(reader(listOf(language), language, null)).use { engine ->
                        val own = engine.inOwnSymbols(rows.map { it.text }, rows.first().context(rates))
                        rows.zip(own).forEach { (row, text) -> samples["$language|${row.text}"] = JsonPrimitive(text) }
                    }
                }
        }
        assertSamples(samples, File(System.getProperty("unitcast.samples")).resolveSibling("symbols.json"))
    }

    private fun assertSamples(samples: Map<String, JsonElement>, file: File) {
        if (java.lang.Boolean.getBoolean("unitcast.updateSamples")) {
            val json = samples.entries.joinToString(",\n", "{\n", "\n}\n") { (key, sample) ->
                "  ${gson.toJson(key)}: ${gson.toJson(sample)}"
            }
            file.writeText(json)
        }
        val fixtures = JsonParser.parseString(file.readText()).asJsonObject
        assertEquals(samples.keys, fixtures.keySet())
        for ((key, actual) in samples) {
            assertEquals(fixtures[key], actual, "Regenerate $key with :bindings:test -PupdateSamples")
        }
    }
}
