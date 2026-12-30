package net.akazakov.unitcast.calculation

import android.icu.text.DateTimePatternGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.converter.startingUnits
import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.UnitWord
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.units.ExchangeRates
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.util.Locale
import java.util.Optional
import java.util.concurrent.ConcurrentHashMap
import kotlin.jvm.optionals.getOrNull

/** More answers than fit on a tablet, so that a change of the window needs no new calculation. */
private const val MOST_ANSWERS = 24

/** The real engine. It is built in the background as soon as this object exists. */
class EngineCalculator(
    scope: CoroutineScope,
    private val rates: () -> ExchangeRates,
    private val is24Hour: () -> Boolean,
    private val favourites: suspend () -> Map<String, Double>,
) : Calculator {
    private val engine = scope.async(Dispatchers.Default) { Engine() }

    /** The words found so far. A word depends on what the user prefers, so they serve one state of it. */
    @Volatile
    private var words = Words(Locale.ROOT, emptyList())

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
            val engine = engine.await()
            val response = engine.answer(request)
            val ranked = liked.keys.toList()
            val known = (ranked + startingUnits(locale.country)).distinct()
            val words = wordsFor(locale, ranked)
            val units = engine.unitsAfter(request, response, known) { key ->
                words.getOrPut(key) { Optional.ofNullable(engine.wordFor(key, request)) }.getOrNull()
            }
            Calculation(response, current.date, now.atZone(zone).toLocalDate(), units)
        }

    private fun wordsFor(locale: Locale, liked: List<String>): MutableMap<String, Optional<UnitWord>> {
        val known = words.takeIf { it.locale == locale && it.favourites == liked }
        return (known ?: Words(locale, liked).also { words = it }).byUnit
    }

    private class Words(val locale: Locale, val favourites: List<String>) {
        val byUnit = ConcurrentHashMap<String, Optional<UnitWord>>()
    }
}

/** How [locale] writes numbers and dates, and the clock that the user has set. */
internal fun localeDataOf(locale: Locale, is24Hour: Boolean): LocaleData {
    val symbols = DecimalFormatSymbols.getInstance(locale)
    val pattern = DateTimePatternGenerator.getInstance(locale).getBestPattern("yMd")
    val order = when (pattern.first { it in "yMLd" }) {
        'y' -> DateOrder.YearFirst
        'd' -> DateOrder.DayFirst
        else -> DateOrder.MonthFirst
    }
    return LocaleData(locale.country, symbols.decimalSeparator, symbols.groupingSeparator, order, is24Hour)
}
