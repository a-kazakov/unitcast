package net.akazakov.unitcast.model

import net.akazakov.unitcast.bindings.FormulaWords
import java.time.Month

/** The model needs the units of everyday life. The table begins with them, and its end has rare ones. */
private const val MOST_UNITS = 81

/** The context of the model is small, and some scripts need many tokens. */
private const val MOST_NAMES = 2_500

/** Puts the [words] that the engine reads into the places of the [template], like `{units}`, `{today}` or `{mile}`. */
internal fun instructionOf(template: String, words: FormulaWords): String {
    val symbols = words.units.associate { it.key to it.symbol } +
        words.months.mapIndexed { index, name -> Month.of(index + 1).name.lowercase() to name } +
        mapOf("today" to words.today, "now" to words.now, "units" to unitsOf(words))
    return PLACE.replace(template.trim()) { match ->
        symbols[match.groupValues[1]] ?: error("The instruction has no word for ${match.value}")
    }
}

/** Each unit with its names in the active languages, as long as there is room for them. */
private fun unitsOf(words: FormulaWords): String {
    var room = MOST_NAMES
    return words.units.take(MOST_UNITS).joinToString { unit ->
        val names = unit.names.joinToString("; ")
        room -= names.length
        if (names.isEmpty() || room < 0) unit.symbol else "${unit.symbol} ($names)"
    }
}

private val PLACE = Regex("""\{([a-z-]+)\}""")
