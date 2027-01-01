package net.akazakov.unitcast.calculation

import net.akazakov.unitcast.engine.Engine
import net.akazakov.unitcast.engine.Request
import net.akazakov.unitcast.engine.Response
import net.akazakov.unitcast.engine.ShownAnswer.Kind
import net.akazakov.unitcast.engine.UnitWord
import net.akazakov.unitcast.engine.usualKeyOf

/** How many units a tap can type: enough for the whole width of a tablet. A narrower row scrolls. */
internal const val UNITS_SHOWN = 24

private val numberAtEnd = Regex("""\d[.,]?\s*$""")

/**
 * The units that may follow the text of the [request], or `null` if the text does not tell: then the row should stay as
 * it is. After an amount, these are the units of its answers in their order, and then the [likely] ones that convert
 * it, and otherwise the [likely] ones, the best first. More digits never change the row. [wordOf] says how to type a
 * unit after a number.
 */
internal fun Engine.unitsAfter(
    request: Request,
    response: Response,
    likely: List<String>,
    wordOf: (String) -> UnitWord?,
): List<UnitWord>? {
    val words = when {
        response is Response.Answered && response.answers.first().kind != Kind.Number -> {
            val units = response.answers.mapNotNull { it.key }.map(::usualKeyOf) + likely
            targetsAmong(units.distinct().filter(response::convertsTo).asSequence(), request)
        }

        response is Response.Answered || request.text.isBlank() || numberAtEnd.containsMatchIn(request.text) ->
            likely.asSequence().mapNotNull(wordOf)

        else -> null
    }
    return words?.take(UNITS_SHOWN)?.toList()
}
