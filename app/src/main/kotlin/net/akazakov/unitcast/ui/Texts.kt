package net.akazakov.unitcast.ui

import androidx.annotation.StringRes
import net.akazakov.unitcast.R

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

/** The spaces inside of `December 30, 2026` and `2:15:00 pm`. */
private val innerSpaces = Regex("""(?<=\p{L}) (?=\d{1,2}, \d{4})|(?<=\p{L} \d{1,2},) (?=\d{4})|(?<=:\d\d) (?=\p{L})""")

/** The same text, but no line breaks in the middle of a date or a time. It is for the screen only, not for a copy. */
internal fun String.unbroken(): String = replace(innerSpaces, "\u00a0")
