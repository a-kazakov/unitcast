package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.tree.UnitExpression
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.UnitSet
import net.akazakov.unitcast.units.compareTo
import net.akazakov.unitcast.units.key

/** From this many of the largest unit on, nobody reads an amount in several units. */
private val largestCount = Fraction.of(1_000)

/** The answer for an [amount] in one of the sets of units that people use together, if there is a useful one. */
internal class CombinedChoice(
    private val amount: Amount,
    private val request: AnswerRequest,
    private val scores: Scores,
    private val conversion: Conversion,
    /** The amount in base units as this unit counts them. */
    private val sizeFor: (UnitExpression) -> Fraction,
    /** Whether people use a unit for this kind of amount. */
    private val isOfKind: (Candidate) -> Boolean,
) {
    private val best: Pair<UnitSet, Answer.Combined>? = UnitData.sets
        .filter { set -> set.units.map(::Candidate).all { it.dimension == amount.dimension && isOfKind(it) } }
        .filter { it.regions.isEmpty() || request.region in it.regions || scores.isLiked(it) }
        .sortedWith(
            compareByDescending<UnitSet> { scores.of(it) }
                .thenByDescending { set -> scores.of(set.units.map { it.id }.toSet()) }
                .thenByDescending { request.region in it.regions },
        )
        .map { it to answerIn(it) }
        .find { (_, answer) -> isUseful(answer) }

    private fun answerIn(set: UnitSet): Answer.Combined {
        val units = set.units.map { Candidate(it).unit }
        return combinedAnswer(sizeFor(units.first()), units, conversion)
    }

    /** Whether the [answer] has several parts, which people can read, and differs from what the query says. */
    private fun isUseful(answer: Answer.Combined): Boolean =
        answer.parts.size > 1 && answer.parts.first().number < largestCount &&
            answer.parts.map { it.number to it.unit.key() } != amount.parts.map { it.number to it.unit.id }

    /** How much the user uses the set of the answer, if the [unit] is part of it, and otherwise zero. */
    fun usesWith(unit: Candidate): Double =
        best?.first?.takeIf { set -> set.units.any { it.id == unit.key } }?.let(scores::of) ?: 0.0

    /**
     * The other [answers] and this one: after the one in its largest unit, or else after the main one, but before all
     * whose units have a smaller [score] than the set.
     */
    fun placedAmong(answers: List<Answer.Quantity>, score: (Candidate) -> Double): List<Answer> {
        val (set, answer) = best ?: return answers
        val largest = answers.indexOfFirst { it.unit.key() == answer.parts.first().unit.key() }
        val lessUsed = answers.indexOfFirst { score(Candidate(it.unit)) < scores.of(set) }
        val usual = maxOf(largest, 0) + 1
        val place = if (lessUsed < 0) usual else minOf(lessUsed, usual)
        return answers.take(place) + answer + answers.drop(place)
    }
}
