package net.akazakov.unitcast.evaluator

import net.akazakov.unitcast.evaluator.EvaluationError.Reason

/** Ends an evaluation. [Evaluator] adds the span of the node that was being calculated. */
internal class CalculationException(val reason: Reason) : RuntimeException()

/** Ends an evaluation with the place of the [error]. */
internal class EvaluationException(val error: EvaluationError, cause: Throwable) : RuntimeException(cause)

internal fun fail(reason: Reason): Nothing = throw CalculationException(reason)
