package net.akazakov.unitcast.ui

import androidx.annotation.StringRes
import net.akazakov.unitcast.R

@StringRes
internal fun Problem.Kind.message(): Int = when (this) {
    Problem.Kind.Unfinished -> R.string.unfinished
    Problem.Kind.UnknownWord -> R.string.unknown_word
    Problem.Kind.InvalidNumber -> R.string.invalid_number
    Problem.Kind.MissingOperator -> R.string.missing_operator
    Problem.Kind.Internal -> R.string.internal_failure
    Problem.Kind.Syntax -> R.string.syntax
    Problem.Kind.IncompatibleUnits -> R.string.incompatible_units
    Problem.Kind.TooComplex -> R.string.too_complex
    Problem.Kind.Undefined -> R.string.undefined
    Problem.Kind.OutOfDomain -> R.string.out_of_domain
    Problem.Kind.TooLarge -> R.string.too_large
    Problem.Kind.MissingRate -> R.string.missing_rate
}
