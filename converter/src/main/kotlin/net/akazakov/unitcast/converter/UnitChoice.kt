package net.akazakov.unitcast.converter

import net.akazakov.unitcast.evaluator.Amount
import net.akazakov.unitcast.parser.core.Fraction
import net.akazakov.unitcast.parser.core.Score
import net.akazakov.unitcast.units.Conversion
import net.akazakov.unitcast.units.Turning
import net.akazakov.unitcast.units.UnitData
import net.akazakov.unitcast.units.key
import net.akazakov.unitcast.units.toDecimal
import net.akazakov.unitcast.units.turning
import net.akazakov.unitcast.units.usual
import kotlin.math.ln

/** Enough digits of a number to say how well it reads. */
private const val DIGITS = 9

/**
 * A [form] with the logarithms of its score without its number and of the hint how well its number [reads], and
 * whether it [fits] the system of the amount.
 */
private class Candidate(val form: Form, val fits: Boolean, private val own: Double, private val reads: Double) {
    /** Whether its number only has a different decimal point from one that is already there. */
    var isShifted: Boolean = false
    val score: Double get() = own + reads + if (isShifted) ln(Score.SHIFTED) else 0.0

    /** Its score among units that only move the decimal point of each other. */
    val scoreAmongShifted: Double get() = own + reads * Score.AMONG_SHIFTED
}

/**
 * The forms for one [amount] of [size] base units, best first: everything that people use for this kind of thing, and
 * what this user has used for it, by its [Score].
 */
internal class UnitChoice(
    conversion: Conversion,
    private val amount: Amount,
    size: Fraction,
    private val request: AnswerRequest,
) {
    private val target = formOf(amount.target)

    /** The unit in which the evaluator gives the amount. If a product has a name, such as Ah, only that is a unit. */
    private val source: Form? = formOf(amount.source)?.let { unit -> nameOf(unit) ?: unit }
    private val family = Families.of(source, amount.dimension)
    private val uses = Uses(request.uses)
    private val numbers = Numbers(conversion, amount, size, target ?: source)

    /** Whether nobody has written the amount down, because the query calculates it. */
    private val isCalculated = !amount.isWritten

    /**
     * Whether the amount is an angle, and the query names no unit of angles. People have one unit for angles, and do
     * not choose it by the number.
     */
    private val isOpen: Boolean = isCalculated && source?.unit?.turning() == Turning.Angle &&
        request.written.none { it.turning() == Turning.Angle }

    /**
     * The units in which the query calculates, first that of the result, if its units are in the query, and then those
     * of the amounts of the same kind that nothing is divided by. A unit of the same size is the same one: W·s is J.
     */
    private val calculated: List<Form> = if (isCalculated) {
        val factors = request.written.flatMap { it.factors }
        val divisors = factors.filter { it.exponent < 0 }.map { it.unit }.toSet()
        val isWritten = factors.map { it.unit }.containsAll(formOf(amount.source)?.factorUnits.orEmpty())
        val others = request.written.map { Form(it) }
            .filter { unit -> unit.dimension == amount.dimension && unit.factorUnits.none { it in divisors } }
        // Nobody has written the unit of a difference of dates or of an open angle, but it is not just any unit either.
        (listOfNotNull(source.takeIf { isWritten }) + others + listOfNotNull(source)).distinctBy { it.key }
    } else {
        emptyList()
    }

    /** Only the form that the query asks for, or else all of them, the best one first. */
    fun answers(): List<Answer> {
        val forms = target?.let { sequenceOf(it) }
            ?: ranked().filterNot(::isGuess).map { uses.withLengths(it, request.written) }
        val answers = forms.mapNotNull(numbers::answerIn).filter { target != null || isNew(it) }.take(request.count)
            .toList().ifEmpty { listOfNotNull(numbers.answerIn(source ?: Form(UnitData.baseUnits(amount.dimension)))) }
        return listOf(numbers.asMain(answers.first())) + answers.drop(1)
    }

    private fun ranked(): Sequence<Form> {
        val scored = when {
            family != null -> placesIn(family, source).map { candidate(it, it.unit, source) }
            source != null -> exchangedFor(source)
            else -> emptyList()
        }
        val inOrder = scored.sortedWith(compareByDescending<Candidate> { it.score }.thenBy { !it.fits })
        return inOrder(inOrder.distinctBy { it.form.key })
    }

    /** The [candidates], best first. Each of them lowers the score of those that only move its decimal point. */
    private fun inOrder(candidates: List<Candidate>): Sequence<Form> = sequence {
        val open = candidates.toMutableList()
        var known = source.takeIf { amount.isWritten && amount.parts.isEmpty() }
        while (open.isNotEmpty()) {
            known?.let { form -> open.filter { numbers.areShifted(form, it.form) }.forEach { it.isShifted = true } }
            val first = open.maxBy { it.score }
            // Of several units that only differ in the decimal point, people want the usual one.
            val best = open.filter { it === first || numbers.areShifted(first.form, it.form) }
                .maxBy { it.scoreAmongShifted }
            open.remove(best)
            known = best.form
            yield(best.form)
        }
    }

    private fun placesIn(family: Family, old: Form?): List<Place> =
        family.placesFor(old, uses.forms + calculated, request.local)

    /**
     * The [unit] itself, all with one of its factors exchanged for something that people use for the same, and those
     * that this user has used.
     */
    private fun exchangedFor(unit: Form): List<Candidate> {
        val exchanged = unit.unit.factors.flatMap { factor ->
            val old = Form(factor.unit)
            Families.of(old, old.dimension)?.let { placesIn(it, old) }.orEmpty()
                .filter { it.unit.isSingle && it.unit.dimension == old.dimension && it.unit.key != old.key }
                .map { candidate(it, unit.exchanged(factor, it.unit.unit.factors.single()), old) }
        }
        // A unit of some family, such as Gy, is for what this family is about, and nothing here suggests that.
        val used = uses.forms
            .filter { !it.isSet && it.dimension == unit.dimension && Families.of(it, it.dimension) == null }
            .map { candidate(Place(it, position = null), it, unit) }
        return listOf(candidate(Place(unit, position = 0), unit, unit)) + exchanged + used
    }

    /**
     * The [form] that has what is at this [place] instead of the [old] unit. Its score is a logarithm: the numbers
     * of some amounts are so large that the score itself would be zero for all units.
     */
    private fun candidate(place: Place, form: Form, old: Form?): Candidate {
        val fits = fits(place.unit, old)
        val order = calculated.indexOfFirst { numbers.areSame(it, form) }.takeIf { it >= 0 }
        val number = if (isOpen || place.unit.hasFreeRatio) Fraction.One else numbers.firstIn(form) ?: Fraction.Zero
        val hints = (if (order == null) 1.0 else Score.CALCULATED) *
            (if (fits) 1.0 else Score.WRONG_SYSTEM)
        val score = ln(Score.of(order ?: place.position, uses.of(place.unit)) * hints)
        return Candidate(form, fits, score, Score.readability(number.toDecimal(DIGITS).toDouble()))
    }

    /** A result stays in the system of its [old] unit, and an amount is usually wanted in the other one. */
    private fun fits(new: Form, old: Form?): Boolean {
        val system = old?.let(Families::systemOf)
        val other = Families.systemOf(new)
        return system == null || (if (isCalculated) other == system else other != null && other != system)
    }

    /**
     * Whether it is unknown if the amount means turns. Five per second is 5 Hz, but not 5 rad/s, so it cannot be shown
     * as revolutions.
     */
    private fun isGuess(form: Form): Boolean = source?.unit?.turning() == null && form.unit.turning() == Turning.Angle

    /** There is no point repeating what the user has written, unless the number is new. */
    private fun isNew(answer: Answer): Boolean = when (answer) {
        is Answer.Combined ->
            answer.parts.size > 1 &&
                answer.parts.map { it.number to it.unit.key() } != amount.parts.map { it.number to it.unit.id }

        is Answer.Quantity -> isCalculated || amount.parts.isNotEmpty() || answer.unit.usual().key() != source?.key

        else -> true
    }

    /** The member of its family that is named after the product [unit], as Ah is after A·h. */
    private fun nameOf(unit: Form): Form? =
        Families.of(unit, amount.dimension)?.members?.find { it.isSingle && it.isNamedAfter(unit) }
}
