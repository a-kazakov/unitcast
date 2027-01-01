package net.akazakov.unitcast.ui

import net.akazakov.unitcast.R
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.localUnits
import net.akazakov.unitcast.calculation.localeDataOf
import net.akazakov.unitcast.calculation.optionsOf
import net.akazakov.unitcast.calculation.unitsAfter
import net.akazakov.unitcast.converter.likelyUnits
import net.akazakov.unitcast.data.HistoryEntry
import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.engine.UnitWord
import net.akazakov.unitcast.engine.usesOfUnits
import net.akazakov.unitcast.parser.core.DateOrder
import net.akazakov.unitcast.parser.core.LocaleData
import net.akazakov.unitcast.units.ExchangeRates
import org.robolectric.RuntimeEnvironment
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

private val engines = ConcurrentHashMap<List<String>, Engine>()

/** How numbers and dates are written where people speak the languages of the tests. */
private fun localeOf(language: String, is24Hour: Boolean) = when (language) {
    "en" -> LocaleData("US", '.', ',', DateOrder.MonthFirst, is24Hour)
    "ar", "hi" -> LocaleData("EG", '.', ',', DateOrder.DayFirst, is24Hour)
    "ja" -> LocaleData("JP", '.', ',', DateOrder.YearFirst, is24Hour)
    else -> LocaleData("DE", ',', '.', DateOrder.DayFirst, is24Hour)
}

/** The date of [calculated] in California, where the user is. In UTC it is already the next one. */
internal val today: LocalDate = LocalDate.of(2026, 12, 29)

private val ratesOfTheDay = ExchangeRates(
    today,
    mapOf(
        "AED" to "3.6725",
        "ALL" to "83.697",
        "AMD" to "356.05",
        "AUD" to "1.5358",
        "AZN" to "1.7",
        "BAM" to "1.8337",
        "BBD" to "2",
        "BDT" to "125.53",
        "BGN" to "1.8337",
        "BRL" to "5.6782",
        "BYN" to "3.0067",
        "CAD" to "1.4366",
        "CHF" to "0.86595",
        "CNY" to "7.3001",
        "CZK" to "23.007",
        "DKK" to "7.0082",
        "EGP" to "57.47",
        "ETB" to "161.38",
        "EUR" to "0.93757",
        "GBP" to "0.79754",
        "GEL" to "2.5854",
        "HKD" to "7.838",
        "HUF" to "342.87",
        "IDR" to "18483",
        "ILS" to "3.3214",
        "INR" to "89.87",
        "IRR" to "2167767",
        "ISK" to "127.14",
        "JMD" to "158.66",
        "JPY" to "155.73",
        "KGS" to "87.46",
        "KHR" to "4085.5",
        "KRW" to "1331.8",
        "KZT" to "453.77",
        "LAK" to "22597",
        "LKR" to "334.05",
        "MKD" to "57.686",
        "MMK" to "2099.3",
        "MNT" to "3627.3",
        "MYR" to "4.0615",
        "NOK" to "9.9402",
        "NPR" to "149.85",
        "NZD" to "1.8605",
        "PHP" to "64.335",
        "PKR" to "276.39",
        "PLN" to "4.1617",
        "RON" to "5.0155",
        "RSD" to "110.1",
        "RUB" to "91.03",
        "SAR" to "3.75",
        "SEK" to "10.526",
        "SGD" to "1.3007",
        "THB" to "34.067",
        "TRY" to "42.93",
        "TTD" to "6.794",
        "TWD" to "33.072",
        "TZS" to "2810.4",
        "UAH" to "45.031",
        "UZS" to "12091",
        "VND" to "25970",
        "ZAR" to "17.843",
    ).mapValues { it.value.toBigDecimal() },
)

/** The history of a user who uses these [units], the first one most. */
internal fun usesOf(vararg units: String): Map<String, Double> =
    units.withIndex().associate { (index, unit) -> unit to (units.size - index).toDouble() }

/**
 * What the real engine says about [text] on December 29, 2026, 9:36 pm Pacific, to a user with [favourites] who speaks
 * [language], or with [languages] in this order, and has lately [spoken] some of them more often. The phone has
 * the locale [home], if there is one.
 */
internal fun calculated(
    text: String,
    picks: List<PickedReading> = emptyList(),
    favourites: Map<String, Double> = emptyMap(),
    ratesDate: LocalDate = today,
    is24Hour: Boolean = false,
    language: String = "en",
    languages: List<String> = listOf(language),
    spoken: Map<String, Double> = emptyMap(),
    home: Locale? = null,
): Calculation {
    val local = home?.let { localUnits(it, ratesOfTheDay) }.orEmpty()
    val engine = engines.getOrPut(languages) { Engine(languages, shown = language) }
    val request = Request(
        text = text,
        locale = home?.let { localeDataOf(it, is24Hour) } ?: localeOf(language, is24Hour),
        now = Instant.parse("2026-12-30T05:36:00Z"),
        zone = ZoneId.of("America/Los_Angeles"),
        rates = ratesOfTheDay,
        options = optionsOf(answers = 24, picks, favourites, spoken, local),
    )
    val response = engine.answer(request)
    val likely = likelyUnits(Locale.US.country, local, usesOfUnits(favourites))
    val units = engine.unitsAfter(request, response, likely) { engine.wordFor(it, request) }
    return Calculation(response, ratesDate, today, units)
}

internal fun unitsAt(
    text: String,
    favourites: Map<String, Double> = emptyMap(),
    language: String = "en",
): List<UnitWord> = calculated(text, favourites = favourites, language = language).units.orEmpty()

internal fun result(
    text: String,
    ratesDate: LocalDate = today,
    is24Hour: Boolean = false,
    language: String = "en",
    languages: List<String> = listOf(language),
): Result {
    val calculation =
        calculated(text, ratesDate = ratesDate, is24Hour = is24Hour, language = language, languages = languages)
    return (outcomeOf(text, calculation) as Outcome.Success).result
}

internal fun quantity(number: String, unit: String, key: String? = unit, isRounded: Boolean = false) =
    ShownAnswer(ShownAnswer.Kind.Quantity, number, unit, key, roundedAt = if (isRounded) 0 else null)

/** A weight that could be a volume. */
internal val ounces = result("8 oz")

/** A city in England or in Alabama. */
internal val birmingham = result("3 pm Birmingham")
internal val francs = result("100 swiss francs")
internal val long = result("(next Friday at 2:15 UTC - now) at (14 USD/h + 2 EUR/day)")
internal val moment = result("3 pm in Tokyo")

/** An answer with a second line. */
internal val rootForm = result("cos(30 deg)")

/** The queries that an empty field offers. */
internal fun examples(): List<String> =
    RuntimeEnvironment.getApplication().resources.getStringArray(R.array.examples).asList()

/** More answers than one query has, to fill large windows. */
internal val crowded = with(ounces) {
    Result(text, parsed, words, answers + francs.answers + result("60 mph").answers + result("1 atm").answers, null)
}

internal val earlier = listOf(
    "240 miles at 60 mph",
    "20% off 80",
    "5 in in cm",
    "350 F in C",
    "6 ft 2 in",
    "100 swiss francs",
).map { HistoryEntry(it, result(it).answers.first().text) }
