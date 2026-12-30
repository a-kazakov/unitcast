package net.akazakov.unitcast.calculation

import android.icu.text.DateTimePatternGenerator
import android.icu.text.DecimalFormatSymbols
import android.icu.util.ULocale
import android.os.LocaleList
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.converter.startingUnits
import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.UnitWord
import net.akazakov.unitcast.engine.languageOf
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.units.ExchangeRates
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.jvm.optionals.getOrNull

/** More answers than fit on a tablet, so that a change of the window needs no new calculation. */
private const val MOST_ANSWERS = 24

/**
 * The real engine. It is built in the background as soon as this object exists, and again after a change of the
 * languages. [shownLanguage] is the one of the texts of the app: the parsed line and the answers use it too.
 */
class EngineCalculator(
    private val scope: CoroutineScope,
    private val shownLanguage: () -> String,
    private val rates: () -> ExchangeRates,
    private val is24Hour: () -> Boolean,
    private val favourites: suspend () -> Map<String, Double>,
) : Calculator {
    private var reader = readerFor(currentLanguages())

    override suspend fun calculate(text: String, picks: List<PickedReading>): Calculation =
        withContext(Dispatchers.Default) {
            val current = rates()
            val locale = Locale.getDefault(Locale.Category.FORMAT)
            val liked = favourites()
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val request = Request(
                text = text,
                locale = localeDataOf(locale, is24Hour()),
                now = now,
                zone = zone,
                rates = current,
                options = optionsOf(MOST_ANSWERS, picks, liked),
            )
            val reader = currentReader()
            val engine = reader.engine.await()
            val response = engine.answer(request)
            val ranked = liked.keys.toList()
            val words = reader.wordsFor(locale, ranked)
            val units = engine.unitsAfter(request, response, ranked, startingUnits(locale.country)) { key ->
                words.getOrPut(key) { Optional.ofNullable(engine.wordFor(key, request)) }.getOrNull()
            }
            Calculation(response, current.date, now.atZone(zone).toLocalDate(), units)
        }

    private fun currentLanguages() = shownLanguage().let { shown -> UsedLanguages(systemLanguages(shown), shown) }

    @Synchronized
    private fun currentReader(): Reader {
        val languages = currentLanguages()
        if (languages != reader.languages) reader = readerFor(languages)
        return reader
    }

    private fun readerFor(languages: UsedLanguages) =
        Reader(languages, scope.async(Dispatchers.Default) { Engine(languages.active, languages.shown) })

    private data class UsedLanguages(val active: List<String>, val shown: String)

    /** An [engine] for the [languages]. */
    private class Reader(val languages: UsedLanguages, val engine: Deferred<Engine>) {
        /** The words found so far. A word depends on what the user prefers, so they serve one state of it. */
        @Volatile
        private var words = Words(Locale.ROOT, emptyList())

        fun wordsFor(locale: Locale, liked: List<String>): MutableMap<String, Optional<UnitWord>> {
            val known = words.takeIf { it.locale == locale && it.favourites == liked }
            return (known ?: Words(locale, liked).also { words = it }).byUnit
        }
    }

    private class Words(val locale: Locale, val favourites: List<String>) {
        val byUnit = ConcurrentHashMap<String, Optional<UnitWord>>()
    }
}

/** Queries can be written in the [shown] language, in those of the system, and in English. */
private fun systemLanguages(shown: String): List<String> {
    val system = LocaleList.getDefault()
    return (listOf(shown) + (0..<system.size()).mapNotNull { languageOf(system[it].toLanguageTag()) } + "en").distinct()
}

/** How [locale] writes numbers with the digits 0 to 9, and dates, and the clock that the user has set. */
internal fun localeDataOf(locale: Locale, is24Hour: Boolean): LocaleData {
    val symbols = DecimalFormatSymbols.getInstance(ULocale.forLocale(locale).setKeywordValue("numbers", "latn"))
    val pattern = DateTimePatternGenerator.getInstance(locale).getBestPattern("yMd")
    val order = when (pattern.first { it in "yMLd" }) {
        'y' -> DateOrder.YearFirst
        'd' -> DateOrder.DayFirst
        else -> DateOrder.MonthFirst
    }
    return LocaleData(locale.country, symbols.decimalSeparator, symbols.groupingSeparator, order, is24Hour)
}
