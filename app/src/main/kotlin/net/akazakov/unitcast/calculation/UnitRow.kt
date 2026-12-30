package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.engine.UnitWord
import java.util.Locale

/** How many units a tap can type: enough for the whole width of a tablet. A narrower row scrolls. */
internal const val UNITS_SHOWN = 24

private val americanUnits = listOf("USD", "EUR", "mile", "kilometer", "pound", "kilogram", "fahrenheit", "celsius")
private val metricUnits = listOf("USD", "EUR", "kilometer", "mile", "kilogram", "pound", "celsius", "fahrenheit")

/** Regions that measure in miles or in degrees Fahrenheit. */
private val americanRegions = setOf("US", "LR", "BS", "BZ", "KY", "PW", "FM", "MH")

private val numberAtEnd = Regex("""\d[.,]?\s*$""")

/** What people in the region of [locale] start with, before the app knows their own units. */
internal fun defaultUnits(locale: Locale): List<String> =
    if (locale.country in americanRegions) americanUnits else metricUnits

/**
 * The units of [known], best first, that may follow the text of the [request], or `null` if the text does not tell:
 * then the row should stay as it is. More digits never change the row. After an amount, the units of its answers follow
 * the known ones, and only those that convert it are there. [wordOf] says how to type a unit.
 */
internal fun Engine.unitsAfter(
    request: Request,
    response: Response,
    known: List<String>,
    wordOf: (String) -> UnitWord?,
): List<UnitWord>? {
    val words = when {
        response is Response.Answered && response.answers.first().kind != Kind.Number -> {
            val units = (known + response.answers.mapNotNull { it.key }).distinct().filter(response::convertsTo)
            targetsAmong(units.asSequence().mapNotNull(wordOf), request)
        }

        response is Response.Answered || request.text.isBlank() || numberAtEnd.containsMatchIn(request.text) ->
            known.asSequence().mapNotNull(wordOf)

        else -> null
    }
    return words?.take(UNITS_SHOWN)?.toList()
}
