package net.akazakov.unitcast.cli

import com.google.gson.GsonBuilder
import net.akazakov.unitcast.calculation.*
import net.akazakov.unitcast.converter.likelyUnits
import net.akazakov.unitcast.data.*
import net.akazakov.unitcast.engine.*
import net.akazakov.unitcast.language.localeOf
import net.akazakov.unitcast.parser.core.*
import net.akazakov.unitcast.rates.exchangeRatesFrom
import java.time.*
import java.util.Locale
import java.io.File

private data class Input(
    val text:String = "",
    val active:List<String> = listOf("en"),
    val shown:String = "en",
    val format:String = "en",
    val region:String? = null,
    val now:String = "2026-12-30T05:36:00Z",
    val zone:String = "America/Los_Angeles",
    val hourly:Boolean? = null,
    val count:Int = 24,
    val picks:List<String> = emptyList(),
    val favourites:String = "",
    val languages:String = "",
    val copy:Int? = null
)

public fun main() {
    val gson = GsonBuilder().serializeNulls().disableHtmlEscaping().create()
    val rates = checkNotNull(exchangeRatesFrom(File(System.getenv("RATES")).readText()))
    val pool = java.util.concurrent.Executors.newFixedThreadPool(System.getenv("UNITCAST_WORKERS")?.toInt() ?: 4)
    val engines = object:LinkedHashMap<Pair<List<String>, String>, Engine>() {
        override fun removeEldestEntry(eldest:MutableMap.MutableEntry<Pair<List<String>,String>,Engine>?): Boolean = size > 3
    }
    val elapsed = java.util.concurrent.atomic.AtomicLong()
    val rows = java.util.concurrent.atomic.AtomicLong()
    fun compute(line:String):String {
        val q = gson.fromJson(line, Input::class.java)
        val time = Instant.parse(q.now)
        val scores = Scores.decoded(q.favourites)
        val spoken = Scores.decoded(q.languages)
        val hour = time.truncatedTo(java.time.temporal.ChronoUnit.HOURS)
        val liked = scores.ranked(hour)
        val languages = spoken.ranked(hour)
        val local = localUnits(Locale.forLanguageTag("und-" + q.region.orEmpty()), rates)
        val picks = q.picks.mapNotNull(PickedReading::decoded)
        val locale = with(localeOf(q.format)) {
            LocaleData(q.region ?: region, decimalSeparator, groupSeparator, dateOrder, q.hourly ?: is24Hour, hasPairs)
        }
        val request = Request(q.text, locale, time, ZoneId.of(q.zone), rates, optionsOf(q.count, picks, liked, languages, local))
        val start = System.nanoTime()
        val config = q.active to q.shown
        val engine = synchronized(engines) { engines.getOrPut(config) { Engine(q.active, q.shown) } }
        val result = engine.answer(request)
        val likely = likelyUnits(locale.region, local, usesOfUnits(liked), engine.versionsFor(request))
        val buttons = engine.unitsAfter(request, result, likely) { engine.wordFor(it, request) }
        val duration = System.nanoTime() - start
        if (rows.getAndIncrement() == 0L) System.err.println("First including reader, answer and buttons: ${duration/1000} us")
        elapsed.addAndGet(duration)
        val output = mutableMapOf<String,Any?>("buttons" to buttons)
        fun menus(words:List<WordChoice>) = words.map { w ->
            fun key(r:net.akazakov.unitcast.parser.core.catalog.Reading) = PickedReading.of(w.span,r).reading
            mapOf("span" to w.span, "selected" to key(w.selected), "options" to w.options.map { mapOf("reading" to key(it.reading),"name" to it.name) })
        }
        when (result) {
            is Response.NotUnderstood -> output["error"] = result.error
            is Response.NotComputable -> {
                output["error"] = result.error
                output["parsed"] = result.parsed
                output["menus"] = menus(result.alternatives)
            }
            is Response.Answered -> {
                output["parsed"] = result.parsed
                output["menus"] = menus(result.alternatives)
                output["uses_rates"] = result.usesRates
                output["rates_date"] = rates.date.toString()
                output["many_targets"] = result.hasManyTargets
                output["units"] = result.units
                output["languages"] = result.languages
                output["answers"] = result.answers.map { a ->
                    mapOf("kind" to a.kind, "number" to a.number, "unit" to a.unit, "key" to a.key,
                        "units" to a.units, "numbers" to a.numbers, "text" to a.text, "label" to a.label,
                        "rounded_at" to a.roundedAt, "exact" to a.exact, "copies" to a.copies,
                        "precise" to a.preciseCopies(), "may_be_precise" to a.mayBePrecise, "has_copy_ways" to a.hasCopyWays)
                }
                val seen = result.readings.map { PickedReading.of(it.span,it.reading,true) }
                output["readings"] = seen.map { it.encoded() }
                val remembered = (picks.filterNot { it.isDefault } + seen).distinctBy { it.start }
                output["history"] = HistoryEntry(q.text.trimEnd().replace('\t',' '),result.answers.first().label,remembered).encoded()
                val copied = q.copy?.let { result.answers.getOrNull(it)?.units }.orEmpty()
                output["scores"] = scores.after((result.units+copied).toSet(),emptySet(),time).encoded()
                output["language_scores"] = spoken.after(result.languages,emptySet(),time).encoded()
            }
        }
        return gson.toJson(output)
    }
    try {
        System.`in`.bufferedReader().lineSequence().chunked(128).forEach { lines ->
            val results = lines.map { line -> pool.submit<String> { compute(line) } }
            results.forEach { println(it.get()) }
        }
    } finally { pool.shutdown() }
    System.err.println("rows=$rows total_ns=$elapsed")
}
