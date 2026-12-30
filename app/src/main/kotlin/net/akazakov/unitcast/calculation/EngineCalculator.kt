package net.akazakov.unitcast.calculation

import android.icu.text.DateTimePatternGenerator
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Options
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.units.ExchangeRates
import java.text.DecimalFormatSymbols
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

/** More answers than fit on a tablet, so that a change of the window needs no new calculation. */
private const val MOST_ANSWERS = 24

/** The real engine. It is built in the background as soon as this object exists. */
class EngineCalculator(
    scope: CoroutineScope,
    private val rates: () -> ExchangeRates,
    private val favourites: () -> List<String>,
) : Calculator {
    private val engine = scope.async(Dispatchers.Default) { Engine() }

    override suspend fun calculate(text: String, picks: List<PickedReading>): Calculation =
        withContext(Dispatchers.Default) {
            val current = rates()
            val request = Request(
                text = text,
                locale = localeDataOf(Locale.getDefault(Locale.Category.FORMAT)),
                now = Instant.now(),
                zone = ZoneId.systemDefault(),
                rates = current,
                options = Options(MOST_ANSWERS, picks.mapNotNull { it.toChoice() }, favourites()),
            )
            Calculation(engine.await().answer(request), current.date)
        }
}

/** How [locale] writes numbers and dates. */
internal fun localeDataOf(locale: Locale): LocaleData {
    val symbols = DecimalFormatSymbols.getInstance(locale)
    val pattern = DateTimePatternGenerator.getInstance(locale).getBestPattern("yMd")
    val order = when (pattern.first { it in "yMLd" }) {
        'y' -> DateOrder.YearFirst
        'd' -> DateOrder.DayFirst
        else -> DateOrder.MonthFirst
    }
    return LocaleData(locale.country, symbols.decimalSeparator, symbols.groupingSeparator, order)
}
