package net.akazakov.unitcast.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import net.akazakov.unitcast.R
import net.akazakov.unitcast.engine.ShownAnswer
import net.akazakov.unitcast.parser.core.catalog.Reading
import net.akazakov.unitcast.parser.core.catalog.TemplateFactor
import net.akazakov.unitcast.parser.core.catalog.UnitReading
import net.akazakov.unitcast.parser.core.catalog.ZoneReading

private const val MINUS = '\u2212'
private const val SUPERSCRIPTS = "⁰¹²³⁴⁵⁶⁷⁸⁹"

internal object Tags {
    const val FIELD = "field"
    const val PARSED = "parsed"
    const val ANSWER = "answer"
    const val OPTION = "option"
    const val READING = "reading"
    const val HISTORY = "history"
    const val HISTORY_SCREEN = "history screen"
    const val KEYS = "keys"
    const val UNIT = "unit"
    const val EXAMPLE = "example"
    const val EXPLANATION = "explanation"
}

@StringRes
internal fun Problem.Kind.message(): Int = when (this) {
    Problem.Kind.Unfinished -> R.string.unfinished
    Problem.Kind.UnknownWord -> R.string.unknown_word
    Problem.Kind.InvalidNumber -> R.string.invalid_number
    Problem.Kind.MissingOperator -> R.string.missing_operator
    Problem.Kind.Syntax -> R.string.syntax
    Problem.Kind.IncompatibleUnits -> R.string.incompatible_units
    Problem.Kind.TooComplex -> R.string.too_complex
    Problem.Kind.Undefined -> R.string.undefined
    Problem.Kind.OutOfDomain -> R.string.out_of_domain
    Problem.Kind.TooLarge -> R.string.too_large
    Problem.Kind.MissingRate -> R.string.missing_rate
}

/** The answer as the user reads and copies it. */
@Composable
internal fun ShownAnswer.words(): String = when {
    kind != ShownAnswer.Kind.FromNow -> text
    text.startsWith(MINUS) -> stringResource(R.string.ago, text.drop(1))
    else -> stringResource(R.string.from_now, text.removePrefix("+"))
}

/** The spaces inside of `December 30, 2026` and `2:15:00 pm`. */
private val innerSpaces = Regex("""(?<=\p{L}) (?=\d{1,2}, \d{4})|(?<=\p{L} \d{1,2},) (?=\d{4})|(?<=:\d\d) (?=\p{L})""")

/** The same text, but no line breaks in the middle of a date or a time. It is for the screen only, not for a copy. */
internal fun String.unbroken(): String = replace(innerSpaces, "\u00a0")

/** The full name of a meaning, such as `US fluid ounces`, `miles/hour` or that of a town with its country. */
internal fun Reading.words(): String = when (this) {
    is ZoneReading -> name
    is UnitReading -> unitWords()
}

private fun UnitReading.unitWords(): String {
    val (above, below) = factors.partition { it.exponent > 0 }
    val count = if (count.compareTo(java.math.BigDecimal.ONE) == 0) "" else "${count.toPlainString()} "
    return count + above.joinToString("·") { it.words(it.unit.many) } +
        below.joinToString("") { "/" + it.words(it.unit.one) }
}

private fun TemplateFactor.words(name: String): String {
    val size = kotlin.math.abs(exponent)
    return if (size == 1) name else name + size.toString().map { SUPERSCRIPTS[it - '0'] }.joinToString("")
}
