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
 * The units that may follow the text of the [request], or `null` if the text gives no clue: then the row should stay as
 * it is. The [liked] ones come first, the best before the others, and the [starting] ones last. More digits never
 * change
 * the row. After an amount, only those that convert it are there, and the units of its answers come before the starting
 * ones, which know nothing about it. [wordOf] says how to type a unit after a number.
 */
internal fun Engine.unitsAfter(
    request: Request,
    response: Response,
    liked: Collection<String>,
    starting: List<String>,
    wordOf: (String) -> UnitWord?,
): List<UnitWord>? {
    val words = when {
        response is Response.Answered && response.answers.first().kind != Kind.Number -> {
            val units = liked + response.answers.mapNotNull { it.key } + starting
            targetsAmong(units.map(::usualKeyOf).distinct().filter(response::convertsTo).asSequence(), request)
        }

        response is Response.Answered || request.text.isBlank() || numberAtEnd.containsMatchIn(request.text) ->
            (liked + starting).map(::usualKeyOf).distinct().asSequence().mapNotNull(wordOf)

        else -> null
    }
    return words?.take(UNITS_SHOWN)?.toList()
}
