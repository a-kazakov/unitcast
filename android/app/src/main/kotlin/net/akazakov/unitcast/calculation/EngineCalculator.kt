package net.akazakov.unitcast.calculation

import android.icu.text.DateTimePatternGenerator
import android.icu.text.DecimalFormat
import android.icu.text.DecimalFormatSymbols
import android.icu.text.NumberFormat
import android.icu.util.ULocale
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import net.akazakov.unitcast.bindings.Cancellation
import net.akazakov.unitcast.bindings.Context
import net.akazakov.unitcast.bindings.FormulaWords
import net.akazakov.unitcast.bindings.Order
import net.akazakov.unitcast.bindings.Reader
import net.akazakov.unitcast.bindings.Span
import net.akazakov.unitcast.bindings.reader
import net.akazakov.unitcast.rates.ExchangeRates
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** More answers than fit on a tablet, so resizing the window needs no new calculation. */
private const val MOST_ANSWERS = 24
private const val QUERY_LIMIT_MS = 3_000L

/** Only the query deadline returns null. Cancellation by a newer edit propagates to the caller. */
internal suspend fun <T : Any> Deferred<T>.awaitQuery(stop: () -> Unit): T? {
    var delivered = false
    try {
        val result = withTimeoutOrNull(QUERY_LIMIT_MS) { await() }
        delivered = result != null
        return result
    } finally {
        if (!delivered) {
            stop()
            cancel()
        }
    }
}

/**
 * The real engine. It is built in the background as soon as the [activeLanguages] are known, and again after a change
 * of the languages. [shownLanguage] is that of the interface: the parsed line and the answers
 * use it too.
 */
class EngineCalculator(
    private val scope: CoroutineScope,
    private val activeLanguages: Flow<List<String>>,
    private val shownLanguage: () -> String,
    /** The locale of the system, whatever language the user has chosen for the app. */
    private val home: () -> Locale,
    private val rates: () -> ExchangeRates,
    private val is24Hour: () -> Boolean,
    private val favourites: suspend () -> Map<String, Double>,
    /** How much the user writes in each language. */
    private val languageScores: suspend () -> Map<String, Double>,
) : Calculator,
    FormulaReader {
    private var cached: Session? = null
    private val zones by lazy { DeviceZones.latest() }

    init {
        scope.launch { currentReader() }
    }

    override suspend fun calculate(text: String, picks: List<PickedReading>): Calculation =
        withContext(Dispatchers.Default) {
            withDeadline { stop -> answer(text, picks, stop) } ?: Calculation(
                Response.Failure("too_complex", Span(0, text.length)),
                rates().date,
                Instant.now().atZone(ZoneId.systemDefault()).toLocalDate(),
                emptyList(),
            )
        }

    override suspend fun words(): FormulaWords = withContext(Dispatchers.Default) {
        checkNotNull(currentReader().await().formulaWords(contextOf(rates(), Instant.now(), ZoneId.systemDefault())))
    }

    override suspend fun foreignNumbers(phrase: String, formula: String): List<String> =
        withContext(Dispatchers.Default) {
            // Without a complete comparison, no number is known.
            withDeadline { stop ->
                val context = contextOf(rates(), Instant.now(), ZoneId.systemDefault(), stop = stop)
                currentReader().await().foreignNumbers(phrase, formula, context) ?: listOf(formula)
            } ?: listOf(formula)
        }

    /** Null if the engine has not finished before the deadline. */
    private suspend fun <T : Any> withDeadline(ask: suspend (Cancellation) -> T): T? {
        val stop = Cancellation()
        val pending = scope.async(Dispatchers.Default) { ask(stop) }
        return try {
            pending.awaitQuery(stop::cancel)
        } finally {
            // Native code may still be unwinding when the caller moves on.
            pending.invokeOnCompletion { stop.close() }
        }
    }

    private suspend fun answer(text: String, picks: List<PickedReading>, stop: Cancellation): Calculation {
        val engine = currentReader().await()
        val current = rates()
        val now = Instant.now()
        val zone = ZoneId.systemDefault()
        val output = engine.answer(text, contextOf(current, now, zone, picks, stop))
        val reason = output.error?.reason
        if (reason == "internal" || reason == "invalid_context") {
            Log.e("Unitcast", "Calculation failed ($reason)")
        }
        return Calculation(output.response(), current.date, now.atZone(zone).toLocalDate(), output.buttons)
    }

    /**
     * The [queries] with the symbols of the units that the buttons have for a user with these active [languages]. What
     * the engine would read in another way then stays as it is.
     */
    suspend fun inOwnSymbols(languages: List<String>, queries: List<String>): List<String> =
        withContext(Dispatchers.Default) {
            val engine = readerFor(languages, shownLanguage()).await()
            engine.inOwnSymbols(queries, contextOf(rates(), Instant.now(), ZoneId.systemDefault()))
        }

    private suspend fun contextOf(
        rates: ExchangeRates,
        now: Instant,
        zone: ZoneId,
        picks: List<PickedReading> = emptyList(),
        stop: Cancellation? = null,
    ): Context {
        val locale = localeDataOf(Locale.getDefault(Locale.Category.FORMAT), is24Hour())
        return Context(
            now.toEpochMilli(),
            zone.id,
            locale.region,
            locale.decimalSeparator.toString(),
            locale.groupSeparator.toString(),
            locale.dateOrder,
            locale.is24Hour,
            locale.hasPairs,
            checkNotNull(rates.snapshot),
            picks.map(PickedReading::encoded),
            favourites().encoded(now),
            languageScores().encoded(now),
            localUnits(home(), rates).toList(),
            MOST_ANSWERS,
            stop,
        )
    }

    private suspend fun currentReader() = readerFor(activeLanguages.first(), shownLanguage())

    @Synchronized
    private fun readerFor(active: List<String>, shown: String): Deferred<Reader> {
        cached?.takeIf { it.active == active && it.shown == shown }?.let { return it.reader }
        val next = scope.async(Dispatchers.Default) { checkNotNull(reader(active, shown, zones)) }
        cached = Session(active, shown, next)
        return next
    }

    private class Session(val active: List<String>, val shown: String, val reader: Deferred<Reader>)
}

/** DataStore has already decayed the scores to the present hour. */
private fun Map<String, Double>.encoded(now: Instant) =
    entries.joinToString("\n") { (key, score) -> "$score\t${now.toEpochMilli()}\t$key" }

internal class LocaleData(
    val region: String,
    val decimalSeparator: Char,
    val groupSeparator: Char,
    val dateOrder: Order,
    val is24Hour: Boolean,
    val hasPairs: Boolean,
)

/** The separators of [locale] between the digits 0 to 9. */
internal fun symbolsOf(locale: Locale): DecimalFormatSymbols =
    DecimalFormatSymbols.getInstance(ULocale.forLocale(locale).setKeywordValue("numbers", "latn"))

/** How [locale] writes numbers with the digits 0 to 9, and dates, and the clock that the user has set. */
internal fun localeDataOf(locale: Locale, is24Hour: Boolean): LocaleData {
    val symbols = symbolsOf(locale)
    val pattern = DateTimePatternGenerator.getInstance(locale).getBestPattern("yMd")
    val order = when (pattern.first { it in "yMLd" }) {
        'y' -> Order.YEAR_FIRST
        'd' -> Order.DAY_FIRST
        else -> Order.MONTH_FIRST
    }
    // ICU gives this pattern for every number system.
    val hasPairs = (NumberFormat.getInstance(locale) as? DecimalFormat)?.secondaryGroupingSize == 2
    return LocaleData(locale.country, symbols.decimalSeparator, symbols.groupingSeparator, order, is24Hour, hasPairs)
}
