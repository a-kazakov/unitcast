package net.akazakov.unitcast.calculation

import android.icu.text.DateTimePatternGenerator
import android.icu.text.DecimalFormat
import android.icu.text.DecimalFormatSymbols
import android.icu.text.NumberFormat
import android.icu.util.ULocale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.converter.likelyUnits
import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.UnitWord
import net.akazakov.unitcast.engine.usesOfUnits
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
 * The real engine. It is built in the background as soon as the [activeLanguages] are known, and again after a change
 * of the languages. [shownLanguage] is the one of the texts of the app: the parsed line and the answers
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
) : Calculator {
    private var reader: Reader? = null

    init {
        scope.launch { currentReader() }
    }

    override suspend fun calculate(text: String, picks: List<PickedReading>): Calculation =
        withContext(Dispatchers.Default) {
            val current = rates()
            val locale = Locale.getDefault(Locale.Category.FORMAT)
            val liked = favourites()
            val local = localUnits(home(), current)
            val spoken = languageScores()
            val now = Instant.now()
            val zone = ZoneId.systemDefault()
            val request = Request(
                text = text,
                locale = localeDataOf(locale, is24Hour()),
                now = now,
                zone = zone,
                rates = current,
                options = optionsOf(MOST_ANSWERS, picks, liked, spoken, local),
            )
            val reader = currentReader()
            val engine = reader.engine.await()
            val response = engine.answer(request)
            val words = reader.wordsFor(Preferences(locale, liked, spoken, local))
            val likely = likelyUnits(locale.country, local, usesOfUnits(liked), engine.versionsFor(request))
            val units = engine.unitsAfter(request, response, likely) { key ->
                words.getOrPut(key) { Optional.ofNullable(engine.wordFor(key, request)) }.getOrNull()
            }
            Calculation(response, current.date, now.atZone(zone).toLocalDate(), units)
        }

    private suspend fun currentReader(): Reader = readerFor(UsedLanguages(activeLanguages.first(), shownLanguage()))

    @Synchronized
    private fun readerFor(languages: UsedLanguages): Reader = reader?.takeIf { it.languages == languages }
        ?: Reader(languages, scope.async(Dispatchers.Default) { Engine(languages.active, languages.shown) })
            .also { reader = it }

    private data class UsedLanguages(val active: List<String>, val shown: String)

    /** An [engine] for the [languages]. */
    private class Reader(val languages: UsedLanguages, val engine: Deferred<Engine>) {
        /** The words found so far, for the latest state of what they depend on. */
        @Volatile
        private var words: Words? = null

        fun wordsFor(preferences: Preferences): MutableMap<String, Optional<UnitWord>> {
            val known = words?.takeIf { it.preferences == preferences }
            return (known ?: Words(preferences).also { words = it }).byUnit
        }
    }

    /** What decides about the meaning of a word. The scores count, and not only their order. */
    private data class Preferences(
        val locale: Locale,
        val liked: Map<String, Double>,
        val spoken: Map<String, Double>,
        val local: Set<String>,
    )

    private class Words(val preferences: Preferences) {
        val byUnit = ConcurrentHashMap<String, Optional<UnitWord>>()
    }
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
    // ICU gives this pattern for every number system.
    val hasPairs = (NumberFormat.getInstance(locale) as? DecimalFormat)?.secondaryGroupingSize == 2
    return LocaleData(locale.country, symbols.decimalSeparator, symbols.groupingSeparator, order, is24Hour, hasPairs)
}
