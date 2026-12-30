package net.akazakov.unitcast.parser.core.rule

/** Whether [divisor] matches a denominator that is written in the text of [value]. */
public fun Algebra.cancels(value: Operand, divisor: Operand): Boolean =
    divisor.type.kind == ValueType.Kind.Quantity && divisor.type.dimension in value.type.denominators

/** Whether [divisor] matches a denominator of [value], written or only implied by its unit. */
public fun Algebra.cancelsRate(value: Operand, divisor: Operand): Boolean {
    val implied = value.type.impliedRate?.denominator
    return cancels(value, divisor) ||
        (divisor.type.kind == ValueType.Kind.Quantity && divisor.type.dimension == implied)
}

/** What a rate amounts to over [duration], or else [value] divided by it. */
public fun Algebra.spread(value: Operand, duration: Operand): Outcome =
    if (cancelsRate(value, duration)) multiply(value, duration) else divide(value, duration)

/** Multiplies if [divisor] cancels a written denominator of [value], and divides otherwise. */
public fun Algebra.cancelOrDivide(value: Operand, divisor: Operand): Outcome = when {
    value.type.isMoment || divisor.type.kind != ValueType.Kind.Quantity -> incompatible
    cancels(value, divisor) -> multiply(value, divisor)
    else -> divide(value, divisor)
}
