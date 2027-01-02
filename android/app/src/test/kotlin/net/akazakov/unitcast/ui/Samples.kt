package net.akazakov.unitcast.ui

import kotlinx.coroutines.runBlocking
import net.akazakov.unitcast.R
import net.akazakov.unitcast.bindings.AnswerKind
import net.akazakov.unitcast.bindings.CopyText
import net.akazakov.unitcast.bindings.Output
import net.akazakov.unitcast.bindings.Precision
import net.akazakov.unitcast.calculation.Calculation
import net.akazakov.unitcast.calculation.PickedReading
import net.akazakov.unitcast.calculation.ShownAnswer
import net.akazakov.unitcast.calculation.UnitWord
import net.akazakov.unitcast.calculation.response
import net.akazakov.unitcast.data.Example
import net.akazakov.unitcast.data.ExampleFiles
import net.akazakov.unitcast.data.HistoryEntry
import org.robolectric.RuntimeEnvironment
import java.time.LocalDate

internal val today: LocalDate = LocalDate.of(2026, 12, 29)

private val samples by lazy {
    val stream = checkNotNull(Calculation::class.java.getResourceAsStream("/answers.json"))
    stream.bufferedReader().use { com.google.gson.JsonParser.parseReader(it).asJsonObject }
}

private val gson = com.google.gson.GsonBuilder()
    .registerTypeAdapter(
        Precision::class.java,
        com.google.gson.JsonDeserializer<Precision> { _, _, _ -> error("Screen tests require plain copy texts") },
    )
    .create()

private val symbols = gson.fromJson(
    checkNotNull(object {}.javaClass.getResource("/symbols.json")).readText(),
    com.google.gson.JsonObject::class.java,
)

/** The history of a user who uses these [units], the first one most. */
internal fun usesOf(vararg units: String): Map<String, Double> =
    units.withIndex().associate { (index, unit) -> unit to (units.size - index).toDouble() }

/** Prepared screen states for a fixed clock and history. An unexpected request fails the test. */
internal fun calculated(
    text: String,
    picks: List<PickedReading> = emptyList(),
    favourites: Map<String, Double> = emptyMap(),
    ratesDate: LocalDate = today,
    is24Hour: Boolean = false,
    language: String = "en",
    languages: List<String> = listOf(language),
    spoken: Map<String, Double> = emptyMap(),
    region: String? = null,
): Calculation {
    val key = listOfNotNull(
        text,
        picks.map { it.encoded() },
        favourites.toSortedMap(),
        is24Hour,
        language,
        languages,
        spoken.toSortedMap(),
        region,
    )
        .joinToString("|")
    val entry = checkNotNull(samples.get(key)) { "Missing screen sample $key" }
    val output = gson.fromJson(entry, Output::class.java)
    val response = output.response { index ->
        val copies = entry.asJsonObject["answers"].asJsonArray[index].asJsonObject["precise"]
        gson.fromJson(copies, Array<CopyText>::class.java).toList()
    }
    return Calculation(response, ratesDate, today, output.buttons)
}

internal fun unitsAt(
    text: String,
    favourites: Map<String, Double> = emptyMap(),
    language: String = "en",
): List<UnitWord> = calculated(text, favourites = favourites, language = language).units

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
    ShownAnswer(AnswerKind.QUANTITY, number, unit, key, roundedAt = if (isRounded) 0 else null)

/** A weight that could be a volume. */
internal val ounces = result("8 oz")

/** A formula that the on-device model has made of a phrase. */
internal val interpreted =
    (outcomeOf("1 lb in kg", calculated("1 lb in kg"), isInterpreted = true) as Outcome.Success).result

/** A city in England or in Alabama. */
internal val birmingham = result("3 pm Birmingham")
internal val francs = result("100 swiss francs")
internal val long = result("(next Friday at 2:15 UTC - now) at (14 USD/h + 2 EUR/day)")
internal val moment = result("3 pm in Tokyo")

/** An answer with a second line. */
internal val rootForm = result("cos(30 deg)")

/** What an empty field offers at the start with this [number], in the language of the app and in the United States. */
internal fun examples(number: Int = 1): List<Example> {
    val context = RuntimeEnvironment.getApplication()
    val files = ExampleFiles(context, { (language), queries -> queries.map { inOwnSymbols(language, it) } }) { "USD" }
    return runBlocking { files.draw(listOf(context.getString(R.string.language)), number) }
}

/** As the engine writes the [query], see `screen-symbols.jsonl` of the bindings. */
private fun inOwnSymbols(language: String, query: String): String {
    val sample = symbols["$language|$query"]
    return checkNotNull(sample) { "Missing symbols $language|$query" }.asString
}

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
